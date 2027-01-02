import mineflayer from 'mineflayer';
import fs from 'node:fs';

const wait=ms=>new Promise(resolve=>setTimeout(resolve,ms));
const consoleInput=fs.createWriteStream('console.pipe');
const clients=[];
async function consoleCommand(command){await new Promise((resolve,reject)=>consoleInput.write(command+'\n',e=>e?reject(e):resolve()));await wait(600);}
async function connect(name){
  const bot=mineflayer.createBot({host:'127.0.0.1',port:Number(process.env.PORT||25566),username:name,auth:'offline',version:'1.21.11'});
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
  const admin=await connect('SaveOffAdmin');
  const recipient=await connect('SaveOffPeer');
  await attachAndAssert(admin,recipient,'DisabledSaving');
  const playerData='world/playerdata/'+admin.player.uuid+'.dat';
  if(fs.existsSync(playerData))throw new Error('players.disable-saving unexpectedly created playerdata');
  const mail=fs.readFileSync('plugins/SourceChat/mail.yml','utf8');
  if(!/attachment-state: prepared/.test(mail))throw new Error('disabled playerdata saving did not leave the attachment in prepared state');
  if(/attachment-state:\s*(marked|committed|claim-prepared|claim-added|claimed)/.test(mail))
    throw new Error('SourceMail advanced the attachment after playerdata saving was disabled');
  fs.writeFileSync('playerdata-disabled-summary.json',JSON.stringify({playersDisableSaving:true,attachmentStatePrepared:true,senderItemPreserved:true},null,2));
  console.log('PASS: players.disable-saving kept attachment prepared and preserved the live sender item.');
} finally {
  for(const bot of clients)bot.quit();
  consoleInput.end();
  await wait(500);
}
