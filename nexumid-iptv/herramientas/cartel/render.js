// Uso: copiar logo.png (brand_logo_full), wordmark.png (brand_wordmark) y estadio.jpg (hero_live) de app/src/main/res/drawable-nodpi a esta carpeta y ejecutar «node render.js $(pwd)». Cambia la versión con ?v= en cartel.html.
const {chromium}=require('playwright');const dir=process.argv[2];
(async()=>{const b=await chromium.launch({args:['--allow-file-access-from-files']});
for(const [w,h,n] of [[1080,1920,'NexumID-IPTV-vertical'],[1920,1080,'NexumID-IPTV-horizontal']]){
 const p=await b.newPage({viewport:{width:w,height:h}});
 await p.goto('file://'+dir+'/cartel.html?w='+w+'&h='+h);
 await p.waitForSelector('body[data-listo="1"]',{timeout:20000}).catch(()=>console.log('timeout'));
 await p.screenshot({path:dir+'/'+n+'.png'});console.log(n);await p.close()}
await b.close()})();
