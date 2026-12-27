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
  if(c.metricsOutput){
   await context.addInitScript(()=>{
    const supported=PerformanceObserver.supportedEntryTypes||[];
    const v={lcpMs:null,cls:null,interactionLatencyMaxMs:null,interactionCount:0,longTaskCount:null};
    let clsWindow=0,clsFirst=0,clsLast=0;const interactions=new Map();
    const observe=(type,callback,options={})=>{
     if(!supported.includes(type))return false;
     try{new PerformanceObserver(list=>callback(list.getEntries())).observe({type,buffered:true,...options});return true;}catch{return false;}
    };
    observe('largest-contentful-paint',entries=>entries.forEach(e=>{v.lcpMs=e.startTime;}));
    if(observe('layout-shift',entries=>entries.forEach(e=>{
     if(e.hadRecentInput)return;
     if(clsWindow===0||e.startTime-clsLast>=1000||e.startTime-clsFirst>=5000){clsWindow=e.value;clsFirst=e.startTime;}else clsWindow+=e.value;
     clsLast=e.startTime;v.cls=Math.max(v.cls||0,clsWindow);
    })))v.cls=0;
    observe('event',entries=>entries.forEach(e=>{
     if(!e.interactionId)return;interactions.set(e.interactionId,Math.max(interactions.get(e.interactionId)||0,e.duration));
     v.interactionCount=interactions.size;v.interactionLatencyMaxMs=Math.max(...interactions.values());
    }),{durationThreshold:16});
    if(observe('longtask',entries=>{v.longTaskCount=(v.longTaskCount||0)+entries.length;}))v.longTaskCount=0;
    Object.defineProperty(window,'__jmeterMcpExperience',{value:v,writable:false,configurable:false});
   });
  }
  const page=await context.newPage();
  await page.goto(c.startUrl,{waitUntil:'domcontentloaded',timeout:15000});
  if(c.metricsOutput)await page.waitForTimeout(300);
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
  if(c.metricsOutput){
   let metrics={schema:'jmeter-mcp-browser-experience-v1',scope:'final_document_only',available:false};
   if(!page.isClosed()){
    try{
     await page.waitForTimeout(120);
     const observed=await page.evaluate(()=>{
      const nav=performance.getEntriesByType('navigation')[0],v=window.__jmeterMcpExperience||{};
      const finite=x=>typeof x==='number'&&Number.isFinite(x)&&x>=0?x:null;
      return {lcpMs:finite(v.lcpMs),cls:finite(v.cls),interactionLatencyMaxMs:finite(v.interactionLatencyMaxMs),interactionCount:finite(v.interactionCount),longTaskCount:finite(v.longTaskCount),ttfbMs:nav?finite(nav.responseStart):null,domContentLoadedMs:nav?finite(nav.domContentLoadedEventEnd):null,loadMs:nav&&nav.loadEventEnd>0?finite(nav.loadEventEnd):null};
     });
     metrics={...metrics,available:true,...observed};
    }catch{}
   }
   await fs.writeFile(c.tempMetrics,JSON.stringify(metrics),{flag:'wx',mode:0o600});
  }
  await context.close();context=null;
  await fs.chmod(c.tempHar,0o600);
  // Exclusive publication: does not overwrite an existing recording.
  await fs.link(c.tempHar,c.output);
  await fs.unlink(c.tempHar);
  if(c.metricsOutput){await fs.link(c.tempMetrics,c.metricsOutput);await fs.unlink(c.tempMetrics);}
 }catch(e){process.exitCode=1;}
 finally{if(context)await context.close().catch(()=>{});if(browser)await browser.close().catch(()=>{});}
})().catch(()=>{process.exitCode=1});
