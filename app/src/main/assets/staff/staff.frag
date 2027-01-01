#version 300 es
// The staff of light. Every number that moves comes from a StaffPose, so the same file draws every state.
// tools/staff/preview.py runs this exact file on a PC.
precision highp float;
in vec2 vAt;
out vec4 oColor;

uniform vec2 uSize;     // dp
uniform vec4 uRod;      // x, orb y, foot y, unit: all dp
uniform vec2 uFade;     // dp from the bottom where the scene starts to become ground, and where it ends
uniform float uTime, uDay;
uniform vec3 uGround, uHaze, uRodInk, uYou, uAgent, uGateInk;
uniform vec4 uLight;    // power, orb, lit from the foot (0..1), breath
uniform vec4 uCoil;     // turns per unit, spread, loose, turn (phase)
uniform vec4 uFlow;     // packets travelling (phase), their strength, gate, gate height (units from the orb)
uniform vec3 uWing;     // open, strength, beat
uniform vec2 uGone;     // scatter, veil

const int THREADS = 8;
const int FEATHERS = 9;
const float PI = 3.14159265;

float sq(float v) { return v * v; }
float hash(vec2 p) { vec3 q = fract(vec3(p.xyx) * .1031); q += dot(q, q.yzx + 33.33); return fract((q.x + q.y) * q.z); }
float noise(vec2 p) {
  vec2 i = floor(p), f = fract(p); f = f * f * (3. - 2. * f);
  return mix(mix(hash(i), hash(i + vec2(1, 0)), f.x), mix(hash(i + vec2(0, 1)), hash(i + vec2(1, 1)), f.x), f.y);
}

/** A thin bright line with the soft shoulder that light leaves on film. */
float wire(float d, float w) { float q = d * d / (w * w); return exp(-min(q, 30.)) + .22 / (1. + q * .55); }

void main() {
  vec2 p = vec2(vAt.x * uSize.x - uRod.x, vAt.y * uSize.y - uRod.y) / uRod.w;
  float len = (uRod.z - uRod.y) / uRod.w, y = p.y, px = 1. / uRod.w;
  // mist: three turned octaves, so the grid of the noise does not show
  vec2 m = mat2(.8, .6, -.6, .8) * p;
  float mist = noise(m * .9 + vec2(uTime * .03, -uTime * .05)) * .5 + noise(mat2(.6, .8, -.8, .6) * m * 1.9 + vec2(-uTime * .05, uTime * .04)) * .32 + noise(p * 4.3 + uTime * .06) * .18;

  float foot = clamp((len - y) / len, 0., 1.);
  float lit = smoothstep(uLight.z + .015, uLight.z - .05, foot);
  float gate = uFlow.z, held = smoothstep(uFlow.w - .03, uFlow.w + .06, y);
  // A closed gate stops the light below it.
  float power = uLight.x * mix(1., mix(.3, 1.25, held), gate);

  vec3 sum = vec3(0.), dye = vec3(0.);   // white light, and the coloured light of the streams

  // --- the rod
  float on = smoothstep(.1, .17, y), glow = on * lit;
  float ax = abs(p.x);
  float taper = mix(.024, .013, clamp(y / max(len, .01), 0., 1.));
  float core = exp(-sq(ax / (taper * .5))), body = smoothstep(taper + px, taper - px, ax);
  float rim = smoothstep(px * 1.3, 0., abs(ax - taper));
  sum += uRodInk * glow * (core * 1.5 + body * .3 + rim * .25) * (.2 + power);
  sum += uRodInk * on * (rim * .2 + body * .05) * (1. - lit);          // the part not lit yet: bare glass
  // light the rod gives to the mist around it, measured from the lit part of the rod, so it has no edge
  float from = mix(.1, len, 1. - clamp(uLight.z, 0., 1.));
  float away = length(vec2(ax, max(max(from - y, y - len * .8), 0.)));
  vec3 far = mix(uRodInk, vec3(.62, .72, .95), .55);
  sum += (uRodInk * (.34 / (1. + sq(away / .07)) + .17 / (1. + sq(away / .3))) + far * .07 / (1. + sq(away / 1.2))) * uLight.x * (.35 + mist * .95);

  // --- the two streams
  float top = .2, span = max(len - top, .01), v = (y - top) / span;
  if (v > -.05 && v < 1.15) {
    float reach = uCoil.y * smoothstep(-.02, .2, v) * mix(1., .62, clamp(v, 0., 1.));
    float body2 = smoothstep(-.03, .07, v);
    for (int s = 0; s < 2; s++) {
      float side = float(s) * PI;
      vec3 ink = mix(s == 0 ? uYou : uAgent, uGateInk, gate * .88);
      float line = 0., sheet = 0.;
      for (int k = 0; k < THREADS; k++) {
        float u = float(k) / float(THREADS - 1) * 2. - 1.;
        float loose = uCoil.z * (.25 + 1.1 * v);
        float a = uCoil.w + side + y * uCoil.x * 2. * PI + u * loose;
        float r = reach * (1. + u * .16 * uCoil.z);
        float wob = uGone.x * (noise(vec2(y * 3.1 + float(k) * 7.3, uTime * .25 + side)) - .5) * .9 * (.3 + v);
        float X = r * sin(a) + wob, slope = r * cos(a) * uCoil.x * 2. * PI;
        float d = abs(p.x - X) / sqrt(1. + slope * slope);
        float z = cos(a);
        float near = .42 + .58 * smoothstep(-.9, .9, z);
        // behind the rod
        near *= 1. - (1. - step(0., z)) * smoothstep(taper * 1.8, taper * .8, ax) * .85;
        float edge = 1. - .55 * abs(u);
        float packet = .5 + .5 * sin(y * 5.2 - uFlow.x + side * .5 + u * .5);
        float carry = mix(1., .32 + 2.1 * packet * packet * packet * packet, uFlow.y);
        float dust = mix(1., smoothstep(.56, .78, noise(vec2(y * 26. + float(k) * 13.7, X * 30. + uTime * .5))) * 1.6, uGone.x);
        line += wire(d, mix(.0060, .0105, gate) + .0045 * max(z, 0.)) * near * edge * carry * dust;
        sheet += (exp(-d * 13.) + .45 * exp(-d * 4.2)) * near * edge * carry;
      }
      float fade = body2 * smoothstep(1.12, .72, v) * lit;
      dye += ink * (line * .42 + sheet * .05 * (1. - uGone.x * .7)) * fade * (.14 + power);
    }
  }

  // --- where the gate holds: the two streams lock into one bright knot
  if (gate > .01) {
    vec2 k = p - vec2(0., uFlow.w + .07);
    float knot = exp(-dot(k, k) * 260.) * 2.2 + .05 / (1. + dot(k, k) * 70.) * 4.;
    float bar = exp(-sq(k.y / .006)) * smoothstep(.62, .0, abs(k.x)) + exp(-sq(k.y / .03)) * smoothstep(.5, 0., abs(k.x)) * .25;
    dye += uGateInk * (knot + bar * 1.1) * gate * (.75 + .25 * uLight.w);
  }

  // --- the wings: feathers as sheets of light, sharp on the leading edge
  if (uWing.y > .01 && y > -1.5 && y < 1.3) {
    vec2 w = vec2(ax - .035, y - .15);
    float all = 0.;
    for (int k = 0; k < FEATHERS; k++) {
      float u = float(k) / float(FEATHERS - 1);
      float open = mix(-1.02, .34, u) + uWing.z * (.06 + .1 * u), shut = mix(1.12, 1.46, u);
      float a = mix(shut, open, uWing.x), c = cos(a), s = sin(a);
      vec2 q = vec2(w.x * c + w.y * s, -w.x * s + w.y * c);
      float L = mix(mix(.95, .5, u), mix(1.42, .55, u), uWing.x);
      float t = q.x / L;
      if (t < 0. || t > 1.) continue;
      float bend = mix(.05, .42, uWing.x) * (1. - .35 * u);
      float e = q.y - bend * L * (t * t - t * .55);
      float wide = mix(.075, .13, uWing.x) * sqrt(max(t, 0.)) * (1. - t * t);
      float lead = exp(-sq(e / (.0045 + .004 * (1. - t))));
      float vane = (e > 0. ? exp(-e / max(wide, .002)) : exp(e / .006));
      float barb = .78 + .22 * sin(t * 95. * L + e * 120.);
      float show = smoothstep(0., .1, t) * (1. - smoothstep(.72, 1., t));
      all += (lead * .85 + vane * .46 * barb) * show * (1. - .3 * u);
    }
    sum += mix(uRodInk, vec3(dot(uRodInk, vec3(.333))) * 1.15, .35) * all * uWing.y * (.16 + power * .85);
  }

  // --- the orb: a pearl lit from inside
  vec2 o = p - vec2(0., .01);
  float R = .098, r = length(o), in1 = smoothstep(R + px, R - px, r);
  float h = sqrt(max(0., 1. - sq(r / R)));
  vec3 n = vec3(clamp(o / R, -1., 1.), h);   // kept small outside the ball: a large base to pow() overflows
  float key = pow(max(dot(n, normalize(vec3(-.45, -.7, .55))), 0.), 2.), glint = pow(max(dot(n, normalize(vec3(-.35, -.55, .76))), 0.), 42.);
  float ring = pow(1. - h, 2.4);
  vec3 pearl = mix(uRodInk, vec3(1.), .25) * (.1 + key * .5 + uLight.y * (.35 + h * 1.5)) + (uYou * (.5 - o.x / R * .5) + uAgent * (.5 + o.x / R * .5)) * ring * (.25 + uLight.x * .5) + glint * .9;
  dye *= 1. - in1;
  sum = mix(sum, pearl, in1);
  sum += uRodInk * uLight.y * (.42 / (1. + sq(r / .1)) + .16 / (1. + sq(r / .5))) * (1. - in1) * (.55 + mist * .9);

  // what the server has not told us is not drawn as if it were known
  float veil = 1. - uGone.y * (.72 + .28 * mist) * .62;
  sum = mix(sum, vec3(dot(sum, vec3(.3, .5, .2))) * .55, uGone.y) * veil;
  dye = mix(dye, vec3(dot(dye, vec3(.3, .5, .2))) * .55, uGone.y) * veil;

  float down = smoothstep(uSize.y - uFade.x, uSize.y - uFade.y, vAt.y * uSize.y);
  sum *= 1. - down; dye *= 1. - down;

  vec3 night = uGround + (uHaze - uGround) * (1. - down) * (.22 + .6 * mist) * smoothstep(1.9, .2, length(p - vec2(0., .5)) / max(len, 1.) * 1.3);
  night += (1. - exp(-(sum + dye) * 1.35)) * (1. - night * .5);

  // By day the staff stands in bright haze: the streams dye it, the rest is added as light.
  vec3 day = mix(uGround, uHaze * (.97 + .07 * mist), (1. - down) * (1. - .25 * smoothstep(0., uSize.y, vAt.y * uSize.y)));
  float dens = max(max(dye.r, dye.g), dye.b);
  vec3 hue = dye / max(dens, 1e-4);
  day = mix(day, hue * hue * .95, 1. - exp(-dens * 1.25));
  day += smoothstep(1.1, 3.2, dens) * (1. - day) * .8;
  day = 1. - (1. - day) * exp(-sum * 1.25);

  vec3 col = mix(night, day, uDay);
  col += (hash(gl_FragCoord.xy + fract(uTime) * 61.) - .5) / 255.;
  oColor = vec4(clamp(col, 0., 1.), 1.);
}
