#version 300 es
layout(location = 0) in vec2 aAt;
out vec2 vAt;
void main() { vAt = vec2(aAt.x * .5 + .5, .5 - aAt.y * .5); gl_Position = vec4(aAt, 0., 1.); }
