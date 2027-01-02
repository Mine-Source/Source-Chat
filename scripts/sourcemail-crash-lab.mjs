import mineflayer from 'mineflayer';
import fs from 'node:fs';
import path from 'node:path';
import os from 'node:os';
import { spawn } from 'node:child_process';
import { setTimeout as delay } from 'node:timers/promises';
import YAML from 'yaml';
import zlib from 'node:zlib';

// Keep the real-process crash controller isolated to ephemeral CI workspaces.
const root = process.cwd();
const serverJar = path.resolve(process.env.CRASH_LAB_SERVER_JAR || 'server.jar');
const pluginJar = path.resolve(process.env.CRASH_LAB_PLUGIN_JAR || 'SourceChat-lab.jar');
const platform = process.env.CRASH_LAB_PLATFORM || 'paper';
const checkpoint = process.env.CRASH_LAB_CHECKPOINT || 'E1';
const port = Number(process.env.CRASH_LAB_PORT || 25575);
const work = path.resolve(process.env.CRASH_LAB_WORKDIR || 'crash-lab-work');
const tokenName = `SOURCECHAT-CRASHLAB-${checkpoint}-TOKEN`;

if (!['E1', 'E2', 'E3', 'E4', 'E5', 'C1', 'C2', 'C3', 'C4', 'C5', 'C6'].includes(checkpoint)) throw new Error('Unsupported SourceMail checkpoint: ' + checkpoint);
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
function readLabRows() {
  const mailPath = path.join(work, 'plugins', 'SourceChat', 'mail.yml');
  if (!fs.existsSync(mailPath)) throw new Error('SourceMail mail.yml missing');
  const snapshot = YAML.parse(fs.readFileSync(mailPath, 'utf8')) || {};
  return (Array.isArray(snapshot.messages) ? snapshot.messages : []).filter(row => row.subject === 'CrashLab');
}
function persistedMarkerFound() {
  const playerDataDir = path.join(work, 'world', 'playerdata');
  return fs.readdirSync(playerDataDir).filter(name => name.endsWith('.dat')).some(name => {
    const compressed = fs.readFileSync(path.join(playerDataDir, name));
    return zlib.gunzipSync(compressed).includes(Buffer.from('mail-transaction'));
  });
}
async function flushPlayerData(context) {
  const before = serverLog.length;
  server.stdin.write('save-all flush\n');
  await waitFor(() => serverLog.slice(before).includes('Saved the game'), context);
}
async function openLabMailDetail(bot, context) {
  const previousListId = bot.currentWindow?.id;
  bot.chat('/mail inbox');
  await waitFor(() => bot.currentWindow && bot.currentWindow.id !== previousListId
    && bot.currentWindow.slots?.length >= 54 && bot.currentWindow.slots[10]?.name,
    context + ' inbox GUI');
  const inboxId = bot.currentWindow.id;
  await bot.clickWindow(10, 0, 0);
  await waitFor(() => bot.currentWindow && bot.currentWindow.id !== inboxId
    && bot.currentWindow.slots?.length >= 27 && bot.currentWindow.slots[16]?.name,
    context + ' detail GUI');
  return bot.currentWindow;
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
  sender.chat(`/mail attach CrashRecipient CrashLab|${checkpoint} forced process termination`);
  if (checkpoint.startsWith('C')) {
    const mailPathBeforeClaim = path.join(work, 'plugins', 'SourceChat', 'mail.yml');
    await waitFor(() => {
      if (!fs.existsSync(mailPathBeforeClaim)) return false;
      const data = YAML.parse(fs.readFileSync(mailPathBeforeClaim, 'utf8')) || {};
      return (Array.isArray(data.messages) ? data.messages : [])
        .some(row => row.subject === 'CrashLab' && row['attachment-state'] === 'committed' && row.attachment);
    }, 'committed escrow attachment before recipient claim', 45000);
    const recipient = bots.get('CrashRecipient');
    recipient.chat('/mail inbox');
    await waitFor(() => recipient.currentWindow?.slots?.length >= 54
      && recipient.currentWindow.slots[10]?.name, 'SourceMail inbox GUI');
    await recipient.clickWindow(10, 0, 0);
    await waitFor(() => recipient.currentWindow?.slots?.length >= 27
      && recipient.currentWindow.slots[16]?.name === 'hopper', 'SourceMail attachment claim button');
    recipient.clickWindow(16, 0, 0).catch(() => {});
  }
  const checkpointFile = path.join(work, 'control', `${checkpoint}.ready`);
  await waitFor(() => fs.existsSync(checkpointFile) || serverLog.includes(`CRASH_LAB_READY=${checkpoint} PID=`), `${checkpoint} durable checkpoint signal`, 45000);
  const pid = fs.existsSync(checkpointFile)
    ? Number(fs.readFileSync(checkpointFile, 'utf8').trim())
    : server.pid;
  if (pid !== server.pid) throw new Error(`${checkpoint} checkpoint PID ${pid} does not match Paper child ${server.pid}`);
  await delay(250);
  await killAbruptly(pid);
  disconnectAll();

  await startServer(false);
  const recoveredSender = await connect('CrashSender');
  const recoveredRecipient = await connect('CrashRecipient');
  const expectedSenderCount = checkpoint.startsWith('C') ? 0 : (['E1', 'E2', 'E3'].includes(checkpoint) ? 1 : 0);
  const expectedRecipientCount = checkpoint.startsWith('C') && checkpoint !== 'C1' ? 1 : 0;
  await waitFor(() => inventoryTokenCount(recoveredSender) === expectedSenderCount
    && inventoryTokenCount(recoveredRecipient) === expectedRecipientCount,
    `sender/recipient inventories reach expected counts after ${checkpoint} recovery`);
  await delay(1500);
  const mailPath = path.join(work, 'plugins', 'SourceChat', 'mail.yml');
  if (!fs.existsSync(mailPath)) throw new Error('SourceMail mail.yml missing after recovery');
  const snapshot = YAML.parse(fs.readFileSync(mailPath, 'utf8')) || {};
  const rows = Array.isArray(snapshot.messages) ? snapshot.messages : [];
  const labRows = rows.filter(row => row.subject === 'CrashLab');
  if (labRows.length !== 1) throw new Error('Expected exactly one crash-lab message row, got ' + labRows.length);
  const shouldRemainClaimable = ['E4', 'E5', 'C1'].includes(checkpoint);
  if (shouldRemainClaimable) {
    if (!labRows[0].attachment || labRows[0]['attachment-state'] !== 'committed')
      throw new Error(`${checkpoint} recovery did not preserve exactly one committed mailbox attachment`);
  } else if (labRows[0].attachment || labRows[0]['attachment-state']) {
    throw new Error(`${checkpoint} recovery left a reclaimable or pending attachment`);
  }
  if (inventoryTokenCount(recoveredSender) !== expectedSenderCount
      || inventoryTokenCount(recoveredRecipient) !== expectedRecipientCount)
    throw new Error(`${checkpoint} exactly-once invariant failed after recovery`);
  let reportSender = recoveredSender;
  let reportRecipient = recoveredRecipient;
  let reportRows = labRows;
  let replayBlocked = false;
  let secondRestartIdempotent = false;
  let mailboxAttachmentAfterReplay = shouldRemainClaimable;
  const shouldClaimAfterRecovery = ['E4', 'E5', 'C1'].includes(checkpoint);
  const expectedRecipientAfterReplay = shouldClaimAfterRecovery ? 1 : expectedRecipientCount;

  await flushPlayerData(`post-recovery playerdata flush for ${checkpoint}`);
  if (persistedMarkerFound()) throw new Error(`${checkpoint} recovery left a transaction marker in playerdata`);
  if (shouldRemainClaimable) {
    if (!labRows[0].attachment || labRows[0]['attachment-state'] !== 'committed')
      throw new Error(`${checkpoint} must leave exactly one committed attachment claimable`);
  } else if (labRows[0].attachment || labRows[0]['attachment-state']) {
    throw new Error(`${checkpoint} recovery did not clear the aborted/claimed mailbox transaction`);
  }

  const recipient = bots.get('CrashRecipient');
  if (shouldClaimAfterRecovery) {
    const claimableDetail = await openLabMailDetail(recipient, `${checkpoint} post-recovery claim`);
    if (claimableDetail.slots[16]?.name !== 'hopper')
      throw new Error(`${checkpoint} recovery did not expose the one committed attachment for its first claim`);
    recipient.clickWindow(16, 0, 0).catch(() => {});
    await waitFor(() => inventoryTokenCount(recipient) === 1
      && (() => { const rows = readLabRows(); return rows.length === 1 && !rows[0].attachment && !rows[0]['attachment-state']; })(),
      `exactly one post-recovery ${checkpoint} claim`);
    mailboxAttachmentAfterReplay = false;
  }

  const replayDetail = await openLabMailDetail(recipient, `${checkpoint} replay verification`);
  if (replayDetail.slots[16]?.name === 'hopper')
    throw new Error(`${checkpoint} replay exposed a second claim action after the attachment was finalized`);
  if (inventoryTokenCount(reportRecipient) !== expectedRecipientAfterReplay
      || inventoryTokenCount(recipient) !== expectedRecipientAfterReplay)
    throw new Error(`${checkpoint} replay changed the expected recipient inventory count`);
  replayBlocked = true;

  await flushPlayerData(`${checkpoint} pre-second-restart playerdata flush`);
  if (persistedMarkerFound()) throw new Error(`${checkpoint} replay left a transaction marker in playerdata`);
  await stopCleanly();
  disconnectAll();

  await startServer(false);
  const secondSender = await connect('CrashSender');
  const secondRecipient = await connect('CrashRecipient');
  await waitFor(() => inventoryTokenCount(secondSender) === expectedSenderCount
    && inventoryTokenCount(secondRecipient) === expectedRecipientAfterReplay,
    `${checkpoint} inventories remain exactly once after second restart`);
  await delay(1200);
  reportRows = readLabRows();
  if (reportRows.length !== 1 || reportRows[0].attachment || reportRows[0]['attachment-state'])
    throw new Error(`${checkpoint} second restart recreated or retained a claimable mailbox attachment`);
  await flushPlayerData(`${checkpoint} second-restart playerdata flush`);
  if (persistedMarkerFound()) throw new Error(`${checkpoint} second restart left a transaction marker in playerdata`);
  reportSender = secondSender;
  reportRecipient = secondRecipient;
  secondRestartIdempotent = true;
  await stopCleanly();
  console.log(JSON.stringify({ result: 'PASS', checkpoint, platform, forcedSignal: 'SIGKILL', paperPid: pid,
    senderTokenCount: inventoryTokenCount(reportSender), recipientTokenCount: inventoryTokenCount(reportRecipient),
    mailboxAttachment: mailboxAttachmentAfterReplay, attachmentState: reportRows[0]['attachment-state'] ?? null,
    markerAbsent: true,
    replayBlocked,
    secondRestartIdempotent,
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
