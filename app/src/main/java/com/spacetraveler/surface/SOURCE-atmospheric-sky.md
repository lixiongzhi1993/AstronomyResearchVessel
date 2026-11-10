# opengl_sky（大气 / 云公式来源）

- Upstream: https://github.com/shff/opengl_sky
- File referenced: `main.c` fragment shader (`rayleigh` / `mie` / cirrus / cumulus `fbm`)
- License: MIT
- Copyright: Silvio Henrique Ferreira, 2019
- Acquired: 2026-11-03
- Usage: ported into `surface/AtmosphericSky.kt` (Kotlin, CPU path). Constants and
  scattering/cloud structure preserved; coordinate frame adapted to planetary zenith.
