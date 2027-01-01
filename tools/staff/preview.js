// Mirrors StaffRenderer.kt: same programs, same uniforms.
const POSES = JSON.parse(SRC['poses.json']), INKS = JSON.parse(SRC['inks.json']);
const rgb = h => [0, 2, 4].map(i => parseInt(h.slice(i, i + 2), 16) / 255);
for (const s of SHOTS) {
  const c = document.createElement('canvas'), d = (s.d || 2.625) * ZOOM, w = s.w || 412, h = s.h || 460;
  c.width = Math.round(w * d); c.height = Math.round(h * d); document.body.append(c);
  const g = c.getContext('webgl2', {preserveDrawingBuffer: true, antialias: false}), p = g.createProgram();
  for (const [n, k] of [['staff.vert', g.VERTEX_SHADER], ['staff.frag', g.FRAGMENT_SHADER]]) {
    const o = g.createShader(k); g.shaderSource(o, SRC[n]); g.compileShader(o);
    if (!g.getShaderParameter(o, g.COMPILE_STATUS)) { const e = document.createElement('pre'); e.textContent = n + '\n' + g.getShaderInfoLog(o); document.body.append(e); }
    g.attachShader(p, o);
  }
  g.linkProgram(p); g.useProgram(p);
  g.bindBuffer(g.ARRAY_BUFFER, g.createBuffer()); g.bufferData(g.ARRAY_BUFFER, new Float32Array([-1, -1, 1, -1, -1, 1, 1, 1]), g.STATIC_DRAW);
  g.enableVertexAttribArray(0); g.vertexAttribPointer(0, 2, g.FLOAT, false, 0, 0);
  const u = (n, ...v) => g[`uniform${v.length}f`](g.getUniformLocation(p, n), ...v);
  const o = POSES[s.pose], ink = INKS[s.day ? 'day' : 'night'], t = s.t ?? 4, pace = o.pace;
  const breath = .5 + .5 * Math.sin(t * 1.7), turn = s.turn ?? (.9 + pace[0] * t), flow = s.flow ?? pace[1] * t;
  u('uSize', w, h); u('uRod', s.x ?? w / 2, s.top ?? 150, s.foot ?? h + 30, s.unit ?? 120); u('uFade', s.fade0 ?? 120, s.fade1 ?? 0); u('uTime', t); u('uDay', s.day || 0);
  u('uGround', ...rgb(ink.ground)); u('uHaze', ...rgb(ink.haze)); u('uRodInk', ...rgb(ink.rod)); u('uYou', ...rgb(ink.you)); u('uAgent', ...rgb(ink.agent)); u('uGateInk', ...rgb(ink.gate));
  u('uLight', o.light[0], o.light[1] * (s.pose == 'think' ? .75 + .35 * breath : 1), s.step ?? o.light[2], breath);
  u('uCoil', o.coil[0], o.coil[1], o.coil[2], s.pose == "ask" ? -o.coil[0] * (o.flow[2] + .07) * 2 * Math.PI : turn);
  u('uFlow', flow, o.flow[0], o.flow[1], o.flow[2]); u('uWing', o.wing[0], o.wing[1], Math.sin(t * 1.3) * .5 * pace[2]); u('uGone', ...o.gone);
  g.viewport(0, 0, c.width, c.height); g.drawArrays(g.TRIANGLE_STRIP, 0, 4);
}
