// Ride, History and Me screens. The native side is reached through window.Phone (see MainActivity.Bridge).

// Shorthands: element by id, and element with class and text.
const $ = (i) => document.getElementById(i),
  el = (t, c, x) => {
    const e = document.createElement(t);
    if (c) e.className = c;
    if (x != null) e.textContent = x;
    return e;
  };
// Seconds as h:mm:ss, for the stats.
const hm = (s) => {
    const h = Math.floor(s / 3600),
      m = Math.floor((s % 3600) / 60),
      z = String(Math.floor(s % 60)).padStart(2, '0');
    return h ? h + ':' + String(m).padStart(2, '0') + ':' + z : m + ':' + z;
  },
  n0 = (x) => Math.round(x).toLocaleString('en'),
  dayKey = (t) => new Date(t).toDateString();
// Seconds as "23 min" or "1 h 5 min", for the history list.
const mins = (s) =>
  s < 60
    ? 'under 1 min'
    : s < 3600
      ? Math.round(s / 60) + ' min'
      : Math.floor(s / 3600) + ' h ' + Math.round((s % 3600) / 60) + ' min';
// Today, Yesterday, or the full date.
const day = (t) => {
    const d = new Date();
    if (dayKey(t) == dayKey(d)) return 'Today';
    d.setDate(d.getDate() - 1);
    return dayKey(t) == dayKey(d)
      ? 'Yesterday'
      : new Date(t).toLocaleDateString('en-GB', { weekday: 'long', day: 'numeric', month: 'long' });
  },
  clock = (t) => new Date(t).toLocaleTimeString('en-GB', { hour: 'numeric', minute: '2-digit' });
// Start of the current week.
const monday = () => {
  const d = new Date();
  d.setHours(0, 0, 0, 0);
  d.setDate(d.getDate() - ((d.getDay() + 6) % 7));
  return d;
};
// Counts an element's number up or down to x. show turns the number into text.
const calm = matchMedia('(prefers-reduced-motion: reduce)');
const count = (e, x, show, ms = 450) => {
  const from = e.now ?? 0,
    t0 = performance.now(),
    id = (e.run = (e.run || 0) + 1);
  e.now = x;
  if (from == x || calm.matches || document.hidden) return (e.textContent = show(x));
  const step = (t) => {
    if (e.run != id) return;
    const k = Math.min(1, Math.max(0, t - t0) / ms);
    e.textContent = show(k == 1 ? x : from + (x - from) * (1 - (1 - k) ** 3));
    if (k < 1) requestAnimationFrame(step);
  };
  requestAnimationFrame(step);
};
// Creates a Leaflet map. Tiles are served by MainActivity, which caches them.
const newMap = (id, o) => {
  const m = L.map(id, { zoomControl: false, attributionControl: true, ...o });
  m.attributionControl.setPrefix(false);
  L.tileLayer('tile/{z}/{x}/{y}.png', {
    maxZoom: 19,
    attribution: '© <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a> contributors',
  }).addTo(m);
  return m;
};
// Keeps both maps sized to their boxes.
const see = new ResizeObserver(() => {
  map.invalidateSize();
  if (dmap) {
    dmap.invalidateSize();
    if (curPts.length)
      dmap.fitBounds(L.latLngBounds(curPts.map((p) => p.ll)).pad(0.12), { animate: false, maxZoom: 17 });
  }
});
// Parses "lat,lon,seconds,km/h,segment;..." into points.
const parse = (s) =>
  s
    ? s.split(';').map((p) => {
        const a = p.split(',').map(Number);
        return { ll: [a[0], a[1]], t: a[2], v: a[3], seg: a[4] };
      })
    : [];
// Draws a finished route. Each pause starts a new segment, so gaps are not joined.
const route = (m, pts) => {
  const segs = [];
  for (const p of pts) {
    const l = segs[segs.length - 1];
    if (!l || l.seg != p.seg) segs.push({ seg: p.seg, ll: [p.ll] });
    else l.ll.push(p.ll);
  }
  for (const w of [
    ['#fff', 9],
    ['#0b57b7', 5],
  ])
    L.polyline(
      segs.map((s) => s.ll),
      { color: w[0], weight: w[1], opacity: 1, interactive: false },
    ).addTo(m);
};
// Live map: route line with a white outline, and a dot for the current position.
const map = newMap('map').setView([9.08, 8.68], 6),
  casing = L.polyline([], { color: '#fff', weight: 9, interactive: false }).addTo(map),
  line = L.polyline([], { color: '#0b57b7', weight: 5, interactive: false }).addTo(map),
  dot = L.circleMarker([0, 0], {
    radius: 9,
    color: '#fff',
    weight: 3,
    fillColor: '#0b57b7',
    fillOpacity: 1,
    interactive: false,
  });
// Soft ring that shows the position is live. Hidden while GPS is weak.
const ring = L.marker([0, 0], {
  icon: L.divIcon({ className: 'pulse', iconSize: [16, 16] }),
  interactive: false,
  keyboard: false,
});
let follow = true,
  found = false,
  have = 0,
  tracks = [];
// Dragging the map stops it following the rider until "Back to me" is tapped.
map.on('dragstart', () => {
  follow = false;
  $('centre').hidden = false;
});
$('centre').onclick = () => {
  follow = true;
  $('centre').hidden = true;
  if (dot._map) map.setView(dot.getLatLng(), Math.max(map.getZoom(), 16));
};
// Current recording state: idle, riding, paused or cut (stopped by the system).
let state = '',
  waiting = false,
  keep = Phone.keepOn(),
  lastRide = null;
// Polls the native side once a second and updates the ride screen.
// Only route points the page does not have yet are requested.
function tick() {
  let d;
  try {
    d = JSON.parse(Phone.live(have));
  } catch {
    return;
  }
  if (!d.state) return;
  const g = $('gps'),
    fresh = d.here && d.age < 8,
    ok = fresh && d.acc <= 30;
  g.className = ok ? 'ok' : '';
  g.lastChild.textContent = !d.may
    ? 'GPS not allowed yet'
    : !d.gps
      ? 'GPS is off'
      : ok
        ? 'GPS ready'
        : fresh
          ? 'GPS weak'
          : 'Finding GPS…';
  if (d.here) {
    dot.setLatLng(d.here);
    ring.setLatLng(d.here);
    if (ok != !!ring._map) ok ? ring.addTo(map) : ring.remove();
    if (!dot._map) dot.addTo(map);
    if (!found) {
      found = true;
      map.setView(d.here, 16);
    } else if (follow && !$('sRide').hidden) map.panTo(d.here, { animate: false });
  }
  if (d.state != state) {
    const was = state;
    state = d.state;
    const on = state != 'idle';
    $('idle').hidden = on;
    $('live').hidden = !on;
    $('nav').hidden = on;
    $('panel').className = state == 'paused' || state == 'cut' ? 'paused' : '';
    $('pause').textContent = state == 'riding' ? 'Pause' : state == 'cut' ? 'Continue' : 'Resume';
    $('unit').textContent = state == 'riding' ? 'km/h' : state == 'cut' ? 'Your ride was cut off' : 'Paused';
    $('spd').hidden = state != 'riding';
    arm(0);
    if (on) show('sRide');
    else {
      clearTrack();
      if (was) week();
    }
    Phone.screen(state == 'riding' && keep);
    map.invalidateSize();
  }
  if (d.ride) {
    lastRide = d.ride;
    count($('spd'), Math.round(d.speed), Math.round);
    $('lKm').textContent = d.ride.km.toFixed(2);
    $('lT').textContent = hm(d.ride.moving);
    $('lC').textContent = n0(d.ride.kcal);
    $('lMsg').textContent =
      state == 'riding'
        ? d.weak
          ? 'Waiting for a good GPS signal. Your ride is safe.'
          : 'Average ' + d.ride.avg.toFixed(1) + ' km/h'
        : state == 'cut'
          ? 'The phone closed Pedal. Nothing recorded was lost.'
          : 'Nothing is counted while paused.';
    for (const p of parse(d.pts)) {
      const l = tracks[tracks.length - 1];
      if (!l || l.seg != p.seg) tracks.push({ seg: p.seg, ll: [p.ll] });
      else l.ll.push(p.ll);
    }
    if (d.pts) {
      const all = tracks.map((t) => t.ll);
      casing.setLatLngs(all);
      line.setLatLngs(all);
    }
    have = d.n;
  }
}
// Clears the live route.
const clearTrack = () => {
  have = 0;
  tracks = [];
  casing.setLatLngs([]);
  line.setLatLngs([]);
};
const go = () => {
  $('msg').textContent = '';
  clearTrack();
  Phone.start();
  setTimeout(tick, 300);
};
// Checks weight, permission and GPS in that order before starting.
$('start').onclick = () => {
  if (!(Phone.weight() > 0)) {
    const k = parseFloat($('kg0').value);
    if (!(k >= 25 && k <= 250)) {
      $('msg').textContent = 'Type your weight in kg first, for example 70.';
      $('kg0').focus();
      return;
    }
    Phone.setWeight(k);
    weight();
  }
  const d = JSON.parse(Phone.live(0));
  if (!d.may) {
    waiting = true;
    $('msg').textContent =
      'Android will ask to use your location. Choose “Precise” and “While using the app”.';
    Phone.allow();
    return;
  }
  if (!d.gps) {
    $('msg').textContent = 'Turn on Location, then come back and tap Start ride.';
    Phone.gpsSettings();
    return;
  }
  go();
};
// Called by MainActivity when the permission dialog closes.
window.allowed = (ok) => {
  tick();
  if (!waiting) return;
  waiting = false;
  if (ok) $('start').onclick();
  else {
    $('msg').textContent = 'Pedal can’t record without your precise location. ';
    const b = el('button', 'dark', 'Open settings');
    b.style.marginTop = '10px';
    b.onclick = () => Phone.appSettings();
    $('msg').append(b);
  }
};
$('pause').onclick = () => {
  state == 'riding' ? Phone.pause() : Phone.resume();
  setTimeout(tick, 250);
};
let armed = 0;
// Finish needs a second tap within 3 seconds.
const arm = (on) => {
  clearTimeout(armed);
  armed = 0;
  $('stop').textContent = 'Finish';
  $('stop').classList.toggle('armed', !!on);
  if (on) {
    $('stop').textContent = 'Tap again';
    armed = setTimeout(() => arm(0), 3000);
  }
};
// Saves the ride. On a storage error the recording is kept.
$('stop').onclick = () => {
  if (!armed) return arm(1);
  arm(0);
  const r = Phone.finish();
  if (r == 'error') {
    $('lMsg').textContent = 'It could not be saved. The ride is still here. Free some space and try again.';
    return;
  }
  tick();
  if (!r) {
    $('msg').textContent = 'That ride was under 50 metres, so it was not saved.';
    return;
  }
  Phone.screen(false);
  openRide(JSON.parse(r));
};
// SVG element helper.
const NS = 'http://www.w3.org/2000/svg',
  sv = (t, a, x) => {
    const e = document.createElementNS(NS, t);
    for (const k in a) e.setAttribute(k, a[k]);
    if (x != null) e.textContent = x;
    return e;
  };
// Bar chart of kilometres per day for the current week.
function bars(R) {
  const m = monday(),
    W = 340,
    H = 150,
    days = [...Array(7)].map((_, i) => {
      const d = new Date(m);
      d.setDate(d.getDate() + i);
      const r = R.filter((x) => dayKey(x.start) == dayKey(d));
      return { d, km: r.reduce((a, x) => a + x.km, 0), kcal: r.reduce((a, x) => a + x.kcal, 0), n: r.length };
    }),
    top = Math.max(1, ...days.map((d) => d.km)),
    box = $('weekChart'),
    tot = days.reduce((a, d) => [a[0] + d.km, a[1] + d.kcal], [0, 0]);
  const head = el('h2', '', 'This week: ' + tot[0].toFixed(1) + ' km, ' + n0(tot[1]) + ' kcal'),
    tip = el('p', 'mute', tot[0] ? 'Kilometres each day. Tap a day.' : 'No rides yet this week.'),
    s = sv('svg', {
      viewBox: `0 0 ${W} ${H}`,
      role: 'img',
      'aria-label':
        'Kilometres each day this week: ' +
        days
          .map((d) => d.d.toLocaleDateString('en-GB', { weekday: 'long' }) + ' ' + d.km.toFixed(1))
          .join(', '),
    }),
    best = days.reduce((a, d) => (d.km > a.km ? d : a)),
    marks = [];
  s.append(sv('line', { x1: 0, x2: W, y1: 118.5, y2: 118.5, stroke: 'var(--line)' }));
  days.forEach((d, i) => {
    const x = (i * W) / 7 + W / 14,
      h = d.km ? Math.max(4, (d.km / top) * 88) : 0;
    if (h) {
      const r = sv('path', {
        d: `M${x - 11},118V${118 - h + 4}q0,-4 4,-4h14q4,0 4,4V118z`,
        fill: 'var(--bar)',
        class: 'grow',
        style: `animation-delay:${i * 40}ms`,
      });
      marks.push([i, r]);
      s.append(r);
    }
    if (d == best && d.km)
      s.append(sv('text', { x, y: 118 - h - 7, 'text-anchor': 'middle', class: 'v' }, d.km.toFixed(1)));
    s.append(
      sv(
        'text',
        { x, y: 138, 'text-anchor': 'middle', class: dayKey(d.d) == dayKey(Date.now()) ? 'v' : '' },
        'MTWTFSS'[i],
      ),
    );
    const hit = sv('rect', { x: (i * W) / 7, y: 0, width: W / 7, height: H, fill: 'transparent' });
    hit.onpointerenter = hit.onclick = () => {
      marks.forEach(([k, r]) => r.setAttribute('opacity', k == i ? 1 : 0.45));
      tip.textContent =
        d.d.toLocaleDateString('en-GB', { weekday: 'long' }) +
        ': ' +
        (d.n
          ? d.km.toFixed(2) + ' km, ' + n0(d.kcal) + ' kcal, ' + d.n + (d.n == 1 ? ' ride' : ' rides')
          : 'no ride');
    };
    s.append(hit);
  });
  box.replaceChildren(head, tip, s);
}
const dist = (a, b) => map.distance(a, b);
// Line chart of speed over distance, averaged into at most 90 points.
function speedChart(pts) {
  const box = $('oChart');
  box.replaceChildren();
  let d = 0;
  const q = [];
  pts.forEach((p, i) => {
    if (i && pts[i - 1].seg == p.seg) d += dist(pts[i - 1].ll, p.ll);
    q.push([d / 1000, p.v]);
  });
  if (q.length < 8 || d < 200) return;
  const end = q[q.length - 1][0],
    N = Math.min(90, q.length >> 1),
    b = [...Array(N)].map(() => [0, 0]);
  for (const [x, v] of q) {
    const k = Math.min(N - 1, Math.floor((x / end) * N));
    b[k][0] += v;
    b[k][1]++;
  }
  const L0 = b.map((c, i) => (c[1] ? [((i + 0.5) / N) * end, c[0] / c[1]] : null)).filter(Boolean);
  const W = 340,
    H = 170,
    X = (x) => 30 + (x / end) * (W - 38),
    mx = Math.max(10, Math.ceil(Math.max(...L0.map((p) => p[1])) / 10) * 10),
    Y = (v) => 134 - (v / mx) * 112,
    s = sv('svg', { viewBox: `0 0 ${W} ${H}`, role: 'img', 'aria-label': 'Speed through the ride' }),
    tip = el('p', 'mute', 'Speed through the ride, km/h. Touch the line to read it.');
  for (const v of [0, mx / 2, mx])
    s.append(
      sv('line', { x1: 30, x2: W - 8, y1: Y(v), y2: Y(v), stroke: 'var(--line)' }),
      sv('text', { x: 24, y: Y(v) + 5, 'text-anchor': 'end' }, v),
    );
  s.append(
    sv('text', { x: 30, y: 158 }, '0'),
    sv('text', { x: W - 8, y: 158, 'text-anchor': 'end' }, end.toFixed(1) + ' km'),
    sv('polyline', {
      class: 'draw',
      pathLength: 1,
      points: L0.map((p) => X(p[0]).toFixed(1) + ',' + Y(p[1]).toFixed(1)).join(' '),
      fill: 'none',
      stroke: 'var(--bar)',
      'stroke-width': 2,
      'stroke-linejoin': 'round',
      'stroke-linecap': 'round',
    }),
  );
  const c = sv('line', { y1: Y(mx), y2: Y(0), stroke: 'var(--mute)', visibility: 'hidden' }),
    o = sv('circle', {
      r: 5,
      fill: 'var(--bar)',
      stroke: 'var(--page)',
      'stroke-width': 2,
      visibility: 'hidden',
    });
  s.append(c, o);
  s.onpointerdown = s.onpointermove = (e) => {
    const r = s.getBoundingClientRect(),
      x = ((((e.clientX - r.left) / r.width) * W - 30) / (W - 38)) * end,
      p = L0.reduce((a, z) => (Math.abs(z[0] - x) < Math.abs(a[0] - x) ? z : a));
    for (const [k, v] of [
      ['x1', X(p[0])],
      ['x2', X(p[0])],
      ['visibility', 'visible'],
    ])
      c.setAttribute(k, v);
    o.setAttribute('cx', X(p[0]));
    o.setAttribute('cy', Y(p[1]));
    o.setAttribute('visibility', 'visible');
    tip.textContent = p[1].toFixed(1) + ' km/h at ' + p[0].toFixed(1) + ' km';
  };
  box.append(el('h2', '', 'Speed'), tip, s);
}
let R = [];
// Loads all ride summaries, newest first.
const rides = () => (R = JSON.parse(Phone.rides()));
// Weekly totals on the ride screen.
function week() {
  rides();
  const m = +monday(),
    w = R.filter((r) => r.start >= m);
  count($('wKm'), w.reduce((a, r) => a + r.km, 0), (x) => x.toFixed(1), 700);
  count($('wCal'), w.reduce((a, r) => a + r.kcal, 0), n0, 700);
}
// Fills the history screen.
function hist() {
  rides();
  bars(R);
  $('list').replaceChildren(
    ...(R.length
      ? R.map((r) => {
          const b = el('button', 'ride');
          b.append(
            el('b', '', day(r.start)),
            el('b', '', r.km.toFixed(2) + ' km'),
            el('span', '', 'At ' + clock(r.start) + ', ' + mins(r.moving)),
            el('span', '', n0(r.kcal) + ' kcal'),
          );
          b.onclick = () => openRide(r);
          return b;
        })
      : [el('p', 'mute', 'Your rides will be listed here after you finish one.')]),
  );
}
let dmap, cur, curPts;
// Shows one ride: map, stats and speed chart.
function openRide(r) {
  cur = r;
  show('sOne');
  $('oMsg').textContent = '';
  $('del').textContent = 'Delete this ride';
  $('oDay').textContent = day(r.start);
  $('oTime').textContent = clock(r.start) + ' to ' + clock(r.end);
  $('oFacts').replaceChildren(
    ...[
      [r.km.toFixed(2), 'km'],
      [n0(r.kcal), 'kcal burned'],
      [hm(r.moving), 'riding time'],
      [r.avg.toFixed(1), 'km/h average'],
      [r.max.toFixed(1), 'km/h top speed'],
      [r.kg, 'kg, your weight'],
    ].map((f) => {
      const d = el('div');
      d.append(el('b', '', f[0]), el('span', '', f[1]));
      return d;
    }),
  );
  curPts = parse(Phone.points(r.id));
  if (dmap) dmap.remove();
  dmap = newMap('dMap', { scrollWheelZoom: false });
  if (curPts.length) {
    dmap.fitBounds(L.latLngBounds(curPts.map((p) => p.ll)).pad(0.12), { animate: false, maxZoom: 17 });
    route(dmap, curPts);
    for (const [p, f] of [
      [curPts[0], '#fff'],
      [curPts[curPts.length - 1], '#0b57b7'],
    ])
      L.circleMarker(p.ll, {
        radius: 8,
        color: f == '#fff' ? '#0b57b7' : '#fff',
        weight: 3,
        fillColor: f,
        fillOpacity: 1,
        interactive: false,
      }).addTo(dmap);
  } else dmap.setView([9, 8], 6);
  speedChart(curPts);
}
// Builds a Google Maps directions link. The format allows up to nine waypoints.
const mapsUrl = (pts) => {
  const g = (p) => p.ll.map((x) => x.toFixed(5)).join(','),
    mid = [];
  let d = 0;
  const c = pts.map((p, i) => (d += i ? dist(pts[i - 1].ll, p.ll) : 0));
  for (let k = 1; k <= 9; k++) {
    const i = c.findIndex((x) => x >= (d * k) / 10);
    if (i > 0 && i < pts.length - 1 && !mid.includes(pts[i])) mid.push(pts[i]);
  }
  return (
    'https://www.google.com/maps/dir/?api=1&travelmode=walking&origin=' +
    g(pts[0]) +
    '&destination=' +
    g(pts[pts.length - 1]) +
    (mid.length ? '&waypoints=' + encodeURIComponent(mid.map(g).join('|')) : '')
  );
};
$('gmaps').onclick = () => {
  if (curPts.length < 2) return;
  $('oMsg').textContent =
    'Google joins 11 points of your ride by road, so its line can differ a little from yours.';
  Phone.maps(mapsUrl(curPts));
};
$('gpx').onclick = () =>
  ($('oMsg').textContent = Phone.gpx(cur.id)
    ? 'Saved in Downloads, folder Pedal.'
    : 'The file could not be saved.');
let sure = 0;
// Delete needs a second tap.
$('del').onclick = () => {
  if (sure != cur.id) {
    sure = cur.id;
    $('del').textContent = 'Tap again to delete it for good';
    return;
  }
  sure = 0;
  Phone.remove(cur.id);
  week();
  show('sHist');
};
$('back').onclick = () => show('sHist');
// Shows the saved weight, or asks for it on first use.
function weight() {
  const k = Phone.weight();
  $('ask').hidden = k > 0;
  $('wk').hidden = !(k > 0);
  $('kg1').value = k > 0 ? +k.toFixed(1) : '';
}
$('kgSave').onclick = () => {
  const k = parseFloat($('kg1').value);
  if (!(k >= 25 && k <= 250)) {
    $('kgMsg').textContent = 'Type a weight between 25 and 250 kg.';
    return;
  }
  Phone.setWeight(k);
  weight();
  $('kgMsg').textContent = 'Saved.';
};
const me = () => {
  weight();
  $('kgMsg').textContent = '';
  const u = Phone.unlimited();
  $('bat').textContent = u ? 'Pedal is allowed to keep running' : 'Allow it to keep running';
  $('bat').className = u ? 'on' : '';
  $('keep').textContent = keep ? 'Screen stays on' : 'Screen turns off as normal';
  $('keep').className = keep ? 'on' : '';
  $('keep').setAttribute('aria-pressed', keep);
};
$('bat').onclick = () => Phone.battery();
$('keep').onclick = () => {
  keep = !keep;
  Phone.setKeepOn(keep);
  me();
};
// Exports all rides to one JSON file in Downloads.
$('bak').onclick = () => {
  rides();
  const d = new Date(),
    name =
      'Pedal rides ' +
      d.getFullYear() +
      '-' +
      String(d.getMonth() + 1).padStart(2, '0') +
      '-' +
      String(d.getDate()).padStart(2, '0') +
      '.json';
  $('bakMsg').textContent = Phone.save(
    name,
    JSON.stringify({ pedal: 1, kg: Phone.weight(), rides: R.map((r) => ({ sum: r, pts: Phone.points(r.id) })) }),
  )
    ? 'Saved ' + R.length + (R.length == 1 ? ' ride' : ' rides') + ' in Downloads, folder Pedal.'
    : 'The copy could not be saved.';
};
$('res').onclick = () => $('file').click();
// Imports a backup. Rides already on the phone are skipped.
$('file').onchange = async () => {
  const f = $('file').files[0];
  $('file').value = '';
  if (!f) return;
  let d;
  try {
    d = JSON.parse(await f.text());
    if (d.pedal != 1 || !Array.isArray(d.rides)) throw 0;
  } catch {
    $('bakMsg').textContent = 'That file is not a copy from Pedal.';
    return;
  }
  let n = 0;
  for (const r of d.rides) {
    const s = r.sum || {};
    if (
      ['start', 'end', 'km', 'moving', 'kcal', 'max', 'avg', 'kg'].every((k) => Number.isFinite(s[k])) &&
      Phone.put(JSON.stringify(s), String(r.pts || ''))
    )
      n++;
  }
  if (!(Phone.weight() > 0) && d.kg) Phone.setWeight(d.kg);
  weight();
  week();
  $('bakMsg').textContent = n
    ? n + (n == 1 ? ' ride' : ' rides') + ' brought back.'
    : 'You already have all of these rides.';
};
// Switches screens and refreshes the one being opened.
function show(id) {
  for (const s of ['sRide', 'sHist', 'sOne', 'sMe']) $(s).hidden = s != id;
  for (const b of $('nav').children)
    b.className = b.dataset.s == id || (id == 'sOne' && b.dataset.s == 'sHist') ? 'on' : '';
  if (id == 'sHist') hist();
  if (id == 'sMe') me();
  if (id == 'sRide') map.invalidateSize();
  else $(id).scrollTop = 0;
}
for (const b of $('nav').children) b.onclick = () => show(b.dataset.s);
// Called by the Android back button. Returns false when the app should close.
window.goBack = () => {
  if (!$('sOne').hidden) {
    show('sHist');
    return true;
  }
  if ($('sRide').hidden) {
    show('sRide');
    return true;
  }
  return false;
};
document.addEventListener('visibilitychange', () => {
  if (!document.hidden) {
    tick();
    if (!$('sMe').hidden) me();
  }
});
see.observe($('map'));
see.observe($('dMap'));
weight();
week();
tick();
setInterval(() => {
  if (!document.hidden) tick();
}, 1000);
