import mineflayer from 'mineflayer';
import fs from 'node:fs';

const wait=ms=>new Promise(resolve=>setTimeout(resolve,ms));
const consoleInput=fs.createWriteStream('console.pipe');
const clients=[];
async function consoleCommand(command){await new Promise((resolve,reject)=>consoleInput.write(command+'\n',e=>e?reject(e):resolve()));await wait(600);}
async function connect(name){
  const bot=mineflayer.createBot({host:'127.0.0.1',port:Number(process.env.PORT||25567),username:name,auth:'offline',version:'1.21.11'});
  clients.push(bot);
  await new Promise((resolve,reject)=>{
    const timer=setTimeout(()=>reject(new Error(name+' spawn timeout')),45000);
    bot.once('spawn',()=>{clearTimeout(timer);resolve();});
    bot.once('error',reject);
    bot.once('kicked',reason=>reject(new Error(name+' kicked: '+reason)));
  });
  return bot;
}
async function attachAndAssert(admin,recipient,title){
  await consoleCommand('op '+admin.username);
  await consoleCommand('give '+admin.username+' minecraft:diamond 1');
  await wait(500);
  const stack=admin.inventory.items().find(item=>item.name==='diamond');
  if(!stack)throw new Error(admin.username+' was not given a diamond');
  await admin.equip(stack,'hand');
  admin.chat('/mail attach '+recipient.username+' '+title+' | fail closed verification');
  await wait(1800);
  const diamonds=admin.inventory.items().filter(item=>item.name==='diamond').reduce((sum,item)=>sum+item.count,0);
  if(diamonds!==1)throw new Error(admin.username+' lost or duplicated the diamond after an unverified save; count='+diamonds);
}
try{
  const admin=await connect('CorruptAdmin');
  const recipient=await connect('CorruptPeer');
  fs.mkdirSync('world/playerdata',{recursive:true});
  const corruptPath='world/playerdata/'+admin.player.uuid+'.dat';
  fs.mkdirSync(corruptPath); // A directory at the .dat path simulates an unreadable/corrupt playerdata object.
  await attachAndAssert(admin,recipient,'CorruptData');
  let mail=fs.readFileSync('plugins/SourceChat/mail.yml','utf8');
  if(!/attachment-state: prepared/.test(mail))throw new Error('corrupt playerdata did not leave the attachment prepared');
  if(/attachment-state:\s*(marked|committed|claim-prepared|claim-added|claimed)/.test(mail))
    throw new Error('SourceMail advanced a transaction with corrupt playerdata');

  fs.rmSync(corruptPath,{recursive:true,force:true});
  const unwritableAdmin=await connect('NoWriteAdmin');
  const unwritableRecipient=await connect('NoWritePeer');
  await consoleCommand('op '+unwritableAdmin.username);
  await consoleCommand('give '+unwritableAdmin.username+' minecraft:diamond 1');
  await wait(500);
  const stack=unwritableAdmin.inventory.items().find(item=>item.name==='diamond');
  if(!stack)throw new Error('unwritable-path player was not given a diamond');
  await unwritableAdmin.equip(stack,'hand');
  fs.chmodSync('world/playerdata',0o555);
  unwritableAdmin.chat('/mail attach '+unwritableRecipient.username+' UnwritableData | fail closed verification');
  await wait(1800);
  const diamonds=unwritableAdmin.inventory.items().filter(item=>item.name==='diamond').reduce((sum,item)=>sum+item.count,0);
  fs.chmodSync('world/playerdata',0o755);
  if(diamonds!==1)throw new Error('unwritable playerdata directory caused a lost or duplicated live item; count='+diamonds);
  mail=fs.readFileSync('plugins/SourceChat/mail.yml','utf8');
  const prepared=(mail.match(/attachment-state: prepared/g)||[]).length;
  if(prepared<2)throw new Error('corrupt/unwritable playerdata transactions were not kept prepared');
  if(/attachment-state:\s*(marked|committed|claim-prepared|claim-added|claimed)/.test(mail))
    throw new Error('SourceMail advanced a transaction after playerdata read/write failure');
  fs.writeFileSync('playerdata-corrupt-unwritable-summary.json',JSON.stringify({corruptPlayerDataRejected:true,unwritableDirectoryRejected:true,attachmentStatesPrepared:prepared,senderItemsPreserved:true},null,2));
  console.log('PASS: corrupt playerdata and unwritable playerdata directory both stayed prepared and preserved the live sender items.');
} finally {
  fs.chmodSync('world/playerdata',0o755);
  for(const bot of clients)bot.quit();
  consoleInput.end();
  await wait(500);
}
