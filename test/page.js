// Screen tests in headless Chrome with a simulated phone. Run: node test/page.js [screen]
// Screenshots are written to out/shot_<screen>.png. Set CHROME if Chrome is installed elsewhere.
const WEB = +process.argv[3] || 8997,
  PORT = WEB + 400,
  fs = require('fs'),
  http = require('http'),
  path = require('path'),
  { spawn } = require('child_process'),
  W = path.join(__dirname, '../web'),
  OUT = path.join(__dirname, '../out'),
  TILES = path.join(OUT, 'tiles');
fs.mkdirSync(TILES, { recursive: true });
const mock = `<script>const LOG=[];window.onerror=(m,f,l)=>LOG.push('FAIL error '+m+' '+l);window.CALLS=[];
const way=n=>{let la=6.4420,lo=3.4200,o=[],a=.9;for(let i=0;i<n;i++){a+=Math.sin(i/37)*.05+Math.cos(i/90)*.02;la+=Math.cos(a)*.00005;lo+=Math.sin(a)*.00005;o.push([la.toFixed(5),lo.toFixed(5),i,(18+6*Math.sin(i/40)+3*Math.sin(i/9)).toFixed(1),i<n*.6?0:1].join(','))}return o};
const DAY=864e5,mon=(()=>{const d=new Date();d.setHours(7,10,0,0);return +d})(),ALL=way(1400),mk=(ago,n,km,kcal)=>{const s=mon-ago*DAY;return{sum:{id:String(s),start:s,end:s+n*1000,km,moving:n,kcal,max:27.4,avg:km/n*3600,kg:70},pts:ALL.slice(0,n).join(';')}};
let DB=location.hash=='#new'?[]:[mk(0,1400,7.52,201.4),mk(1,900,4.81,130),mk(2,1300,12.3,340),mk(9,700,3.1,88)],SIM={state:'idle',n:0},KG=location.hash=='#new'?0:70,MAY=location.hash!='#new',GPS=true,KEEP=false,UN=false;
window.Phone={live(f){const o={state:SIM.state,may:MAY,gps:GPS,here:ALL[Math.min(SIM.n||1399,1399)].split(',').slice(0,2).map(Number),acc:6,age:1};if(SIM.state!='idle'){o.ride={km:SIM.n*.0056,moving:SIM.n,kcal:SIM.n*.15,max:25,avg:20.2,kg:KG,start:mon,end:mon+SIM.n*1000,id:'5'};o.speed=SIM.state=='riding'?21.4:0;o.n=SIM.n;o.pts=ALL.slice(f,SIM.n).join(';')}return JSON.stringify(o)},
allow(){CALLS.push('allow');setTimeout(()=>{MAY=window.DENY?false:true;allowed(MAY)},50)},start(){CALLS.push('start');SIM={state:'riding',n:20}},pause(){SIM.state='paused'},resume(){SIM.state='riding'},finish(){if(window.FULL)return'error';const r=mk(0,SIM.n,SIM.n*.0056,SIM.n*.15);r.sum.id='77';r.sum.start+=1;const s=SIM.n<9?'':JSON.stringify(r.sum);if(s)DB.unshift(r);SIM={state:'idle',n:0};return s},
rides:()=>JSON.stringify(DB.map(r=>r.sum)),points:id=>(DB.find(r=>r.sum.id==id)||{pts:''}).pts,remove(id){DB=DB.filter(r=>r.sum.id!=id);return true},put(s,p){s=JSON.parse(s);if(DB.some(r=>r.sum.id==s.id))return false;DB.push({sum:s,pts:p});return true},weight:()=>KG,setWeight(k){KG=k},keepOn:()=>KEEP,setKeepOn(k){KEEP=k},screen(o){window.SCREEN=o},save(n,t){window.SAVED=t;return true},gpx(){return true},maps(u){window.URLM=u},gpsSettings(){CALLS.push('gps')},appSettings(){CALLS.push('app')},unlimited:()=>UN,battery(){UN=true}}</script>`;
const drive = `<script>(async()=>{const w=t=>new Promise(r=>setTimeout(r,t)),T=(n,c)=>LOG.push((c?'ok   ':'FAIL ')+n),H=location.hash;const end=async()=>{T('fits the phone '+document.documentElement.scrollWidth,document.documentElement.scrollWidth<=innerWidth);await fetch('/log',{method:'POST',body:H+'\\n'+LOG.join('\\n')})};await w(600);
if(H=='#new'){T('asks weight first',!$('ask').hidden&&$('wk').hidden);if(window.PIC)return;$('start').click();T('no weight, no ride: '+$('msg').textContent,/weight/.test($('msg').textContent)&&!CALLS.length);$('kg0').value='72';window.DENY=1;$('start').click();await w(200);T('refused location explained',/precise location/.test($('msg').textContent)&&!CALLS.includes('start'));DENY=0;$('start').click();await w(600);T('starts after allowing',CALLS.includes('start')&&!$('live').hidden&&KG==72);SIM.n=5;$('stop').click();$('stop').click();await w(100);T('short ride not kept',/under 50 metres/.test($('msg').textContent)&&!$('idle').hidden);return end()}
await w(1500);T('week totals '+$('wKm').textContent+' '+$('wCal').textContent,+$('wKm').textContent>7);if(H=='#home')return end();
$('start').click();await w(1500);T('riding, menu hidden',!$('live').hidden&&$('nav').hidden&&$('spd').textContent=='21');SIM.n=900;await w(1200);T('numbers: '+[$('lKm'),$('lT'),$('lC')].map(x=>x.textContent).join(' '),$('lKm').textContent=='5.04'&&$('lT').textContent=='15:00'&&$('lC').textContent=='135');T('route drawn once, two parts',tracks.length==2&&tracks[0].ll.length+tracks[1].ll.length==900);const box=x=>x.getElement().getBoundingClientRect();T('route and dot can be seen',(()=>{const m=$('map').getBoundingClientRect(),d=box(dot),l=box(line);return d.width>=15&&d.left>m.left&&d.right<m.right&&d.top>m.top&&d.bottom<m.bottom&&l.width+l.height>60})());if(H=='#riding')return end();
$('pause').click();await w(400);T('paused',$('panel').className=='paused'&&$('pause').textContent=='Resume');if(H=='#paused')return end();$('pause').click();await w(400);T('resumed',$('panel').className=='');SIM.state='cut';await w(1200);T('cut off ride offers to continue',$('pause').textContent=='Continue'&&/cut off/.test($('unit').textContent));$('pause').click();await w(400);
$('stop').click();T('finish needs two taps',$('stop').textContent=='Tap again'&&state=='riding');window.FULL=1;$('stop').click();T('failed save keeps the ride',/still here/.test($('lMsg').textContent)&&state=='riding');FULL=0;$('stop').click();$('stop').click();await w(500);T('shows the finished ride',!$('sOne').hidden&&/5.04/.test($('oFacts').textContent)&&!!$('oChart').querySelector('polyline'));T('google maps link',(()=>{$('gmaps').click();const u=new URL(URLM);return u.searchParams.get('waypoints').split('|').length==9&&u.searchParams.get('origin')=='6.44203,3.42004'||LOG.push(URLM)&&false})());if(H=='#one')return end();
$('del').click();T('delete needs two taps',DB.length==5);$('del').click();T('deleted, back to list',DB.length==4&&!$('sHist').hidden&&document.querySelectorAll('.ride').length==4);$('weekChart').querySelector('rect').dispatchEvent(new Event('pointerenter'));T('tap a day: '+$('weekChart').querySelector('p').textContent,/Monday: /.test($('weekChart').querySelector('p').textContent));if(H=='#hist')return end();
document.querySelector('.ride').click();await w(100);T('back button',goBack()&&!$('sHist').hidden&&goBack()&&!$('sRide').hidden&&!goBack());show('sMe');$('kg1').value='900';$('kgSave').click();T('silly weight refused',KG==70);$('kg1').value='71.5';$('kgSave').click();T('weight saved',KG==71.5);$('bat').click();me();T('battery button',/is allowed/.test($('bat').textContent));$('keep').click();T('screen choice',KEEP===true);
$('bak').click();const all=SAVED;DB=[];const put=async t=>{const d=new DataTransfer();d.items.add(new File([t],'a.json'));$('file').files=d.files;$('file').onchange();await w(150)};await put(all);T('rides come back: '+$('bakMsg').textContent,DB.length==4&&DB[0].pts.length>1000);await put(all);T('no doubles',DB.length==4);await put('{"x":1}');T('wrong file refused',/not a copy/.test($('bakMsg').textContent));if(H!='#dark')$('bakMsg').textContent='';end()})()</script>`;
const page = fs
  .readFileSync(W + '/index.html', 'utf8')
  .replace('<title>', mock + '<title>')
  .replace('</body>', drive + '</body>');
let asked = 0,
  bad = [];
const srv = http
  .createServer(async (q, r) => {
    if (q.method == 'POST') {
      let b = '';
      q.on('data', (d) => (b += d)).on('end', () => {
        r.end();
        srv.got(b);
      });
      return;
    }
    const p = q.url.slice(1).split('?')[0];
    if (p == 'app/') return (r.setHeader('content-type', 'text/html'), r.end(page));
    const m = p.match(/^app\/tile\/(\d+)\/(\d+)\/(\d+)\.png$/);
    if (m) {
      const f = TILES + '/' + m.slice(1).join('_');
      if (!fs.existsSync(f)) {
        asked++;
        const t = await fetch(`https://tile.openstreetmap.org/${m.slice(1).join('/')}.png`, {
          headers: { 'user-agent': 'PedalRideTracker/1.0 (Android)' },
        }).catch(() => ({}));
        if (!t.ok) return r.writeHead(404).end();
        fs.writeFileSync(f, Buffer.from(await t.arrayBuffer()));
      }
      r.setHeader('content-type', 'image/png');
      return r.end(fs.readFileSync(f));
    }
    const f = W + '/' + p.replace('app/', '');
    if (!/^app\/[\w.]+$/.test(p) || !fs.existsSync(f)) {
      bad.push(p);
      return r.writeHead(404).end();
    }
    r.setHeader(
      'content-type',
      f.endsWith('.js') ? 'text/javascript' : f.endsWith('.css') ? 'text/css' : 'font/woff2',
    );
    r.end(fs.readFileSync(f));
  })
  .listen(WEB, async () => {
    for (const [h, dark] of process.argv[2]
      ? process.argv[2].split(',').map((x) => x.split('_'))
      : [['new'], ['home'], ['riding'], ['paused'], ['one'], ['hist'], ['me'], ['riding', 1], ['hist', 1]]) {
      const c = spawn(
        process.env.CHROME || 'C:/Program Files/Google/Chrome/Application/chrome.exe',
        [
          '--headless=new',
          '--user-data-dir=' + OUT + '/prof' + h + (dark ? 'd' : ''),
          '--remote-debugging-port=' + PORT,
          '--window-size=393,800',
          ...(dark
            ? ['--force-dark-mode', '--blink-settings=preferredColorScheme=0']
            : ['--blink-settings=preferredColorScheme=1']),
          'http://127.0.0.1:' + WEB + '/app/#' + h,
        ],
        { stdio: 'ignore' },
      );
      const log = await Promise.race([
        new Promise((ok) => (srv.got = ok)),
        new Promise((ok) => setTimeout(() => ok('#' + h + '\nFAIL no answer'), 30000)),
      ]);
      const L = log.split('\n');
      console.log(L[0] + (dark ? ' dark' : '') + ': ' + L.filter((x) => x.startsWith('ok')).length + ' ok');
      L.slice(1)
        .filter((x) => !x.startsWith('ok'))
        .forEach((x) => console.log(x));
      try {
        await new Promise((r) => setTimeout(r, 1200));
        const t = (await (await fetch('http://127.0.0.1:' + PORT + '/json')).json()).find(
            (x) => x.type == 'page',
          ),
          ws = new WebSocket(t.webSocketDebuggerUrl);
        await new Promise((r) => (ws.onopen = r));
        const call = (id, method, params) =>
          new Promise((r) => {
            ws.addEventListener('message', (e) => {
              const m = JSON.parse(e.data);
              if (m.id == id) r(m.result);
            });
            ws.send(JSON.stringify({ id, method, params }));
          });
        await call(1, 'Emulation.setDeviceMetricsOverride', {
          width: 393,
          height: 800,
          deviceScaleFactor: 1,
          mobile: true,
        });
        await new Promise((r) => setTimeout(r, 900));
        const s = await call(2, 'Page.captureScreenshot', { format: 'png' });
        fs.writeFileSync(`${OUT}/shot_${h}${dark ? '_dark' : ''}.png`, Buffer.from(s.data, 'base64'));
        ws.send(JSON.stringify({ id: 9, method: 'Browser.close' }));
        await new Promise((r) => setTimeout(r, 600));
        ws.close();
      } catch (e) {
        console.log('no picture', e.message);
      }
      c.kill();
      await new Promise((r) => setTimeout(r, 500));
    }
    console.log(
      'map pictures fetched',
      asked,
      'missing',
      bad.filter((x) => x != 'favicon.ico').join() || 'none',
    );
    process.exit();
  });
