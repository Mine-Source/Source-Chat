import mineflayer from 'mineflayer';
import fs from 'node:fs';
import path from 'node:path';
import os from 'node:os';
import { spawn } from 'node:child_process';
import { setTimeout as delay } from 'node:timers/promises';
import YAML from 'yaml';

// Keep the real-process crash controller isolated to ephemeral CI workspaces.
const root = process.cwd();
const serverJar = path.resolve(process.env.CRASH_LAB_SERVER_JAR || 'server.jar');
const pluginJar = path.resolve(process.env.CRASH_LAB_PLUGIN_JAR || 'SourceChat-lab.jar');
const platform = process.env.CRASH_LAB_PLATFORM || 'paper';
const checkpoint = process.env.CRASH_LAB_CHECKPOINT || 'E1';
const port = Number(process.env.CRASH_LAB_PORT || 25575);
const work = path.resolve(process.env.CRASH_LAB_WORKDIR || 'crash-lab-work');
const tokenName = `SOURCECHAT-CRASHLAB-${checkpoint}-TOKEN`;

if (!['E1', 'E2', 'E3', 'E4', 'E5'].includes(checkpoint)) throw new Error('Unsupported escrow checkpoint: ' + checkpoint);
for (const file of [serverJar, pluginJar]) if (!fs.existsSync(file)) throw new Error('Missing lab input: ' + file);
fs.rmSync(work, { recursive: true, force: true });
fs.mkdirSync(path.join(work, 'plugins'), { recursive: true });
fs.copyFileSync(serverJar, path.join(work, 'server.jar'));
fs.copyFileSync(pluginJar, path.join(work, 'plugins', 'SourceChat.jar'));
fs.writeFileSync(path.join(work, 'eula.txt'), 'eula=true\n');
fs.writeFileSync(path.join(work, 'server.properties'),
  `online-mode=false\nserver-port=${port}\nmax-players=8\nview-distance=4\nsimulation-distance=4\nspawn-protection=0\nenable-rcon=false\n`);
fs.mkdirSync(path.join(work, 'control'), { recursive: true });

let server;
let serverLog = '';
function startServer(instrumented) {
  const log = fs.createWriteStream(path.join(work, instrumented ? 'server-instrumented.log' : 'server-recovery.log'));
  server = spawn('java', ['-Xms512M', '-Xmx1G', '-jar', path.join(work, 'server.jar'), '--nogui'], {
    cwd: work, stdio: ['pipe', 'pipe', 'pipe'],
    env: { ...process.env, SOURCECHAT_CRASH_LAB_DIR: instrumented ? path.join(work, 'control') : '' }
  });
  serverLog = '';
  const collect = chunk => { const s = chunk.toString(); serverLog += s; log.write(s); };
  server.stdout.on('data', collect);
  server.stderr.on('data', collect);
  return new Promise((resolve, reject) => {
    const timer = setTimeout(() => reject(new Error('Paper startup timeout\n' + serverLog.slice(-5000))), 120000);
    const poll = async () => {
      while (server && server.exitCode === null) {
        if (serverLog.includes('Done (')) { clearTimeout(timer); resolve(); return; }
        await delay(250);
      }
      clearTimeout(timer);
      reject(new Error('Server exited during startup\n' + serverLog.slice(-5000)));
    };
    poll().catch(reject);
  });
}
async function stopCleanly() {
  if (!server || server.exitCode !== null || server.signalCode !== null) return;
  server.stdin.write('stop\n');
  await Promise.race([
    new Promise(resolve => server.once('exit', resolve)),
    delay(30000).then(() => { throw new Error('Graceful stop timeout'); })
  ]);
}
function killAbruptly(pid) {
  if (!server || server.pid !== pid) throw new Error('Checkpoint PID does not match the direct Paper child process');
  process.kill(pid, 'SIGKILL');
  return new Promise((resolve, reject) => {
    const timer = setTimeout(() => reject(new Error('SIGKILL process exit timeout')), 15000);
    server.once('exit', (code, signal) => {
      clearTimeout(timer);
      if (signal !== 'SIGKILL') reject(new Error('Paper did not terminate via SIGKILL: ' + signal + '/' + code));
      else resolve();
    });
  });
}
const bots = new Map();
async function connect(name) {
  const bot = mineflayer.createBot({ host: '127.0.0.1', port, username: name, auth: 'offline', version: '1.21.11' });
  await new Promise((resolve, reject) => {
    const timer = setTimeout(() => reject(new Error(name + ' spawn timeout')), 60000);
    bot.once('spawn', () => { clearTimeout(timer); resolve(); });
    bot.once('error', reject);
    bot.once('kicked', reason => reject(new Error(name + ' kicked: ' + reason)));
  });
  bots.set(name, bot);
  return bot;
}
function disconnectAll() { for (const bot of bots.values()) try { bot.quit(); } catch {} bots.clear(); }
async function waitFor(check, description, timeout = 30000) {
  const end = Date.now() + timeout;
  while (Date.now() < end) { if (check()) return; await delay(100); }
  throw new Error('Timeout waiting for ' + description);
}
function inventoryTokenCount(bot) {
  return bot.inventory.items().reduce((sum, item) => sum + (item.name === 'diamond' ? item.count : 0), 0);
}
try {
  await startServer(true);
  const sender = await connect('CrashSender');
  await connect('CrashRecipient');
  server.stdin.write(`give CrashSender minecraft:diamond[minecraft:custom_name='{"text":"${tokenName}"}'] 1\n`);
  await waitFor(() => inventoryTokenCount(sender) === 1, 'unique token in sender inventory');
  // Establish a durable pre-transaction baseline: E1 is before SourceMail mutates playerdata.
  server.stdin.write('save-all flush\n');
  await waitFor(() => serverLog.includes('Saved the game'), 'baseline playerdata flush');
  sender.chat('/mail attach CrashRecipient CrashLab|E1 forced process termination');
  const checkpointFile = path.join(work, 'control', `${checkpoint}.ready`);
  await waitFor(() => serverLog.includes(`CRASH_LAB_READY=${checkpoint} PID=`), `${checkpoint} durable checkpoint signal`, 45000);
  if (!fs.existsSync(checkpointFile)) throw new Error(`${checkpoint} gate signalled but checkpoint file is missing: ${checkpointFile}`);
  const pid = Number(fs.readFileSync(checkpointFile, 'utf8').trim());
  if (pid !== server.pid) throw new Error(`${checkpoint} checkpoint PID ${pid} does not match Paper child ${server.pid}`);
  await delay(250);
  await killAbruptly(pid);
  disconnectAll();

  await startServer(false);
  const recoveredSender = await connect('CrashSender');
  const recoveredRecipient = await connect('CrashRecipient');
  const expectedSenderCount = ['E1', 'E2', 'E3'].includes(checkpoint) ? 1 : 0;
  await waitFor(() => inventoryTokenCount(recoveredSender) === expectedSenderCount, `sender inventory reaches expected ${expectedSenderCount} after ${checkpoint} recovery`);
  await delay(1500);
  const mailPath = path.join(work, 'plugins', 'SourceChat', 'mail.yml');
  if (!fs.existsSync(mailPath)) throw new Error('SourceMail mail.yml missing after recovery');
  const snapshot = YAML.parse(fs.readFileSync(mailPath, 'utf8')) || {};
  const rows = Array.isArray(snapshot.messages) ? snapshot.messages : [];
  const labRows = rows.filter(row => row.subject === 'CrashLab');
  if (labRows.length !== 1) throw new Error('Expected exactly one crash-lab message row, got ' + labRows.length);
  const shouldRemainClaimable = ['E4', 'E5'].includes(checkpoint);
  if (shouldRemainClaimable) {
    if (!labRows[0].attachment || labRows[0]['attachment-state'] !== 'committed')
      throw new Error(`${checkpoint} recovery did not preserve exactly one committed mailbox attachment`);
  } else if (labRows[0].attachment || labRows[0]['attachment-state']) {
    throw new Error(`${checkpoint} recovery left a reclaimable or pending attachment`);
  }
  if (inventoryTokenCount(recoveredSender) !== expectedSenderCount || inventoryTokenCount(recoveredRecipient) !== 0)
    throw new Error(`${checkpoint} exactly-once invariant failed after recovery`);
  await stopCleanly();
  console.log(JSON.stringify({ result: 'PASS', checkpoint, platform, forcedSignal: 'SIGKILL', paperPid: pid,
    senderTokenCount: inventoryTokenCount(recoveredSender), recipientTokenCount: inventoryTokenCount(recoveredRecipient),
    mailboxAttachment: shouldRemainClaimable, attachmentState: labRows[0]['attachment-state'] ?? null,
    serverDirectoryReused: true }, null, 2));
} catch (error) {
  console.error(error.stack || String(error));
  console.error('Server log tail:\n' + serverLog.slice(-8000));
  process.exitCode = 1;
} finally {
  disconnectAll();
  if (server && server.exitCode === null) {
    try { await stopCleanly(); } catch { try { process.kill(server.pid, 'SIGKILL'); } catch {} }
  }
}
