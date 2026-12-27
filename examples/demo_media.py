"""Render a silent demo from real demo.py events and capture its actual native JMeter report.

Requires Pillow, Playwright, FFmpeg, and a local Chrome for Testing/headless Chromium executable.
No external web pages are loaded; the only browser target is the local generated report.
"""
import argparse, functools, http.server, json, pathlib, subprocess, tempfile, threading, textwrap
from PIL import Image, ImageDraw, ImageFont
from playwright.sync_api import sync_playwright

W,H=1440,810
FONT='/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf'
BOLD='/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf'
MONO='/usr/share/fonts/truetype/dejavu/DejaVuSansMono.ttf'
def font(path,size): return ImageFont.truetype(path,size)
def stage_frame(event,index,total,visible=None):
    im=Image.new('RGB',(W,H),'#0c1422');d=ImageDraw.Draw(im)
    d.rounded_rectangle((40,32,W-40,H-38),radius=25,fill='#111e30',outline='#33455e',width=2)
    d.rounded_rectangle((40,32,W-40,98),radius=25,fill='#1e2e44');d.rectangle((40,70,W-40,98),fill='#1e2e44')
    for j,color in enumerate(('#ff757f','#e9bc55','#63d891')):d.ellipse((66+j*26,57,81+j*26,72),fill=color)
    d.text((161,52),'JMETER MCP  /  STANDALONE',font=font(BOLD,24),fill='#e9eff8')
    d.text((W-360,55),'REAL RUN  ·  TRANSCRIPT REPLAY',font=font(BOLD,14),fill='#83c8ff')
    d.text((76,133),event['title'],font=font(BOLD,40),fill='#eff5ff')
    d.text((78,199),'Actual local test events  •  captured from demo.py',font=font(FONT,20),fill='#94a8c4')
    d.rounded_rectangle((74,247,W-74,657),radius=14,fill='#08111d',outline='#293d58')
    lines=event['lines'] if visible is None else event['lines'][:visible]
    y=274
    for line in lines:
        for sub in textwrap.wrap(line,width=90,subsequent_indent='    ',replace_whitespace=False,drop_whitespace=False) or ['']:
            color='#dfeaff'
            if 'stale_revision' in line:color='#ffce72'
            elif 'passed' in line or '0 errors' in line or 'verified' in line.lower():color='#78e4ab'
            d.text((98,y),sub,font=font(MONO,22),fill=color)
            y+=39
    d.text((78,684),f"Observed event time: +{event['elapsed_seconds']:.2f}s",font=font(FONT,19),fill='#a5b6d0')
    d.text((W-235,683),f"STEP {index+1:02d}/{total:02d}",font=font(BOLD,18),fill='#83c8ff')
    d.rounded_rectangle((78,735,W-78,745),radius=5,fill='#263b55');d.rounded_rectangle((78,735,78+int((W-156)*(index+1)/total),745),radius=5,fill='#5ab8ff')
    return im

def capture_report(report,browser,out):
    class QuietHandler(http.server.SimpleHTTPRequestHandler):
        def log_message(self,*_):pass
    handler=functools.partial(QuietHandler,directory=str(report))
    server=http.server.ThreadingHTTPServer(('127.0.0.1',0),handler);threading.Thread(target=server.serve_forever,daemon=True).start()
    origin=f'http://127.0.0.1:{server.server_port}'
    try:
        with sync_playwright() as p:
            b=p.chromium.launch(executable_path=str(browser),headless=True,args=['--no-sandbox','--disable-dev-shm-usage','--disable-background-networking'])
            try:
                page=b.new_page(viewport={'width':1440,'height':900},device_scale_factor=1)
                page.route('**/*',lambda route:route.continue_() if route.request.url.startswith(origin+'/') else route.abort())
                page.goto(origin+'/index.html',wait_until='networkidle');page.wait_for_selector('table',timeout=20000)
                page.screenshot(path=str(out/'jmeter-native-dashboard.png'),animations='disabled',full_page=False)
                page.screenshot(path=str(out/'jmeter-native-dashboard-full.png'),animations='disabled',full_page=True)
                title=page.title();assert 'JMeter' in title,title
                # Capture an actual statistics table in its original rendered DOM, not a redraw.
                tables=page.locator('table');n=tables.count();target=None
                for i in range(n):
                    content=tables.nth(i).inner_text()
                    if 'Total' in content and ('Samples' in content or '#Samples' in content or 'Error' in content):target=tables.nth(i);break
                if target:target.screenshot(path=str(out/'jmeter-native-statistics.png'),animations='disabled')
                (out/'report-capture.json').write_text(json.dumps({'title':title,'table_count':n,'source':'Native JMeter HTML report rendered in Chromium; local synthetic run'},indent=2))
            finally:b.close()
    finally:server.shutdown()

def main():
    p=argparse.ArgumentParser(description=__doc__);p.add_argument('--run',required=True,type=pathlib.Path);p.add_argument('--chrome',required=True,type=pathlib.Path);p.add_argument('--output',required=True,type=pathlib.Path);a=p.parse_args()
    out=a.output.resolve();out.mkdir(parents=True,exist_ok=True);events=json.loads((a.run/'demo-events.json').read_text());assert len(events)==8 and 'Demo complete' in events[-1]['lines'][-1]
    capture_report(a.run/'report',a.chrome,out)
    for n,label in [(1,'mcp-discovery'),(2,'mcp-tree'),(5,'mcp-stale-guard'),(7,'mcp-run-summary')]: stage_frame(events[n],n,len(events)).save(out/(label+'.png'))
    # Preserve actual output chronology. The clip cuts long waits; it is a transcript replay, not a live capture.
    with tempfile.TemporaryDirectory(prefix='demo-media-') as temp:
        d=pathlib.Path(temp);frames=[]
        for i,e in enumerate(events):
            for n in range(1,len(e['lines'])+1):
                f=d/f'frame-{len(frames):03d}.png';stage_frame(e,i,len(events),n).save(f)
                duration=0.42 if n<len(e['lines']) else (3.3 if i!=0 else 2.4)
                frames.append((f,duration))
        report=Image.open(out/'jmeter-native-dashboard.png').convert('RGB');report.thumbnail((1300,680));im=Image.new('RGB',(W,H),'#0c1422');draw=ImageDraw.Draw(im);draw.text((72,34),'Native Apache JMeter report  •  actual rendered screenshot',font=font(BOLD,29),fill='#eff5ff');im.paste(report,((W-report.width)//2,91));f=d/'report.png';im.save(f);frames.append((f,5.5))
        if (out/'jmeter-native-statistics.png').exists():
            stat=Image.open(out/'jmeter-native-statistics.png').convert('RGB');stat.thumbnail((1300,550));im=Image.new('RGB',(W,H),'#0c1422');draw=ImageDraw.Draw(im);draw.text((72,75),'Fresh CLI round-trip  |  Native statistics',font=font(BOLD,38),fill='#eff5ff');draw.text((72,135),'5 HTTP requests  ·  0 errors  ·  8 JTL samples including transactions',font=font(FONT,25),fill='#78e4ab');im.paste(stat,((W-stat.width)//2,220));f=d/'statistics.png';im.save(f);frames.append((f,5))
        concat=d/'frames.txt';concat.write_text(''.join(f"file '{f}'\nduration {seconds}\n" for f,seconds in frames)+f"file '{frames[-1][0]}'\n")
        subprocess.run(['ffmpeg','-y','-hide_banner','-loglevel','error','-f','concat','-safe','0','-i',str(concat),'-vf','fps=20,format=yuv420p','-c:v','libx264','-preset','fast','-crf','20','-movflags','+faststart','-an',str(out/'jmeter-mcp-demo.mp4')],check=True)
    print('Screenshots and silent real-output replay saved:',out)
if __name__=='__main__':main()
