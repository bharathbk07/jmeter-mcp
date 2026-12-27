/** Local, disposable Playwright browser context. Never changes OS/browser proxy or CA settings. */
const fs=require('node:fs/promises');
const { chromium }=require(process.argv[2]);
const path=process.argv[3];
(async()=>{
 const c=JSON.parse(await fs.readFile(path,'utf8'));
 const origin=new URL(c.startUrl).origin;
 let browser,context;
 try{
  browser=await chromium.launch({headless:c.headless, ...(c.executable?{executablePath:c.executable}:{}),args:['--no-proxy-server','--disable-background-networking']});
  context=await browser.newContext({serviceWorkers:'block',recordHar:{path:c.tempHar,content:'embed',mode:'full'},ignoreHTTPSErrors:false});
  await context.route('**/*',route=>{const u=new URL(route.request().url());return u.origin===origin?route.continue():route.abort();});
  if(typeof context.routeWebSocket==='function')await context.routeWebSocket('**/*',ws=>ws.close());
  const page=await context.newPage();
  await page.goto(c.startUrl,{waitUntil:'domcontentloaded',timeout:15000});
  for(const step of c.steps){
   if(step.action==='click')await page.locator(step.selector).click({timeout:10000});
   else if(step.action==='fill')await page.locator(step.selector).fill(step.value,{timeout:10000});
   else if(step.action==='wait_text')await page.getByText(step.value,{exact:true}).waitFor({timeout:10000});
   else throw Error('Unsupported recording action');
  }
  await fs.writeFile(c.ready,'ready',{flag:'wx',mode:0o600});
  const end=Date.now()+1000*c.durationSeconds;
  while(Date.now()<end){
   try{await fs.access(c.stop);break;}catch{}
   if(page.isClosed())break;
   await new Promise(r=>setTimeout(r,250));
  }
  await context.close();context=null;
  await fs.chmod(c.tempHar,0o600);
  // Exclusive publication: does not overwrite an existing recording.
  await fs.link(c.tempHar,c.output);
  await fs.unlink(c.tempHar);
 }catch(e){process.exitCode=1;}
 finally{if(context)await context.close().catch(()=>{});if(browser)await browser.close().catch(()=>{});}
})().catch(()=>{process.exitCode=1});
