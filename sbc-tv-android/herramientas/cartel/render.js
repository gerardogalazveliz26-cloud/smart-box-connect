const {chromium}=require('playwright');const fs=require('fs');
(async()=>{const b=await chromium.launch();
const ban=Buffer.from(fs.readFileSync('banderas.json')).toString('base64');
for(const [w,h,n] of [[1080,1920,'cartel_1080x1920'],[1920,1080,'cartel_1920x1080']]){
 const p=await b.newPage({viewport:{width:w,height:h},deviceScaleFactor:1});
 await p.goto('file://'+process.cwd()+'/cartel.html?w='+w+'&h='+h+'&banderas='+encodeURIComponent(ban));
 await p.waitForSelector('body[data-listo="1"]',{timeout:20000}).catch(()=>console.log('fuentes: tiempo agotado'));
 await p.screenshot({path:n+'.png'});console.log(n);await p.close()}
await b.close()})();
