# HORIZON-64 (Android — 3D OpenGL ES & `float64`)

Game simulasi sandbox luar angkasa **3D OpenGL ES 2.0** untuk Android berbasis fisika orbital terverifikasi **IEEE 754 `float64` (`Double`)** tanpa loading screen, dengan konstruksi wahana modular, shader **gravitational lensing `alpha = 4*theta`**, audio vakum, dan mesin gravitasi berbasis kesetaraan konstanta:

$$X = \frac{4}{3}\pi G = 2{,}7957242463805802 \times 10^{-10}\ \text{m}^3/(\text{kg}\cdot\text{s}^2)$$

## Unduh APK
- **v2.0.0-3d (Terbaru — 3D OpenGL ES):** `releases/HORIZON-64-v2.0.0-3d-debug.apk`
- **v1.0.0 (2.5D top-down):** `releases/HORIZON-64-v1.0.0-debug.apk`

## Fitur Utama (v2.0.0-3d)
- **3 Kamera 3D Interaktif:** `3D CHASE` (drag untuk orbit, pinch untuk zoom, double-tap reset), `KOKPIT 3D` (*first-person* diegetik), dan `PETA 3D` (tata surya penuh).
- **Shader GLSL 3D & Lensing GPU:** 1.600 bintang 3D dibelokkan langsung di GPU oleh `alpha = 4*theta` dari Bintang Neutron & Black Hole (`3X`), pencahayaan kontras tinggi `SOL-X`, atmosfer *Fresnel aerobraking*, cincin raksasa gas miring 23°, disk akresi, serta *relativistic polar jets*.

- **Mesin Fisika IEEE 754 `float64` Terverifikasi** (`com.horizon64.sim.physics`):
  - Pemisahan ketat jari-jari fisik tetap **`R`** dan jarak radial/orbit **`r`**.
  - Konstanta: `G = 6.67430e-11`, `c = 299792458.0`, `X = (4/3)*pi*G`, `8*pi*G = 6*X`, `kappa = 6*X/c^4`.
  - Gravitasi & kecepatan lepas: `g = X*rho*R = G*M/R^2 = v_escape^2/(2R)`, `v_escape^2 = 2*g*R = 2*X*rho*R^2 = 2*theta*c^2`, inversi densitas `rho = v_escape^2/(2*X*R^2)`.
  - Batas Black Hole (`3X`): `r_s = 2*g*r^2/c^2 = 2*theta*r = 3*X*M/(2*pi*c^2)`, `M = 2*pi*c^2*r_s/(3*X)`, kondisi kolaps `r < r_s`.
  - Kelengkungan cahaya & lensing bintang: `theta = g*r/c^2 = X*rho_eff*r^2/c^2 = r_s/(2*r)`, defleksi `alpha = 4*theta`, cek balik anomali `g = theta*c^2/r`.
  - Rotasi & geometri: `omega = 2*pi/T_sideris`, `a_cent = omega^2*r`, rasio `a_cent/g_model = omega^2/(X*rho)` (spin-shedding saat mendekati `1.0`), radar horison Pythagoras `r_eksak = (s^2 - h^2)/(2*h)`.
  - Kosmologi sektor datar (`6X`): `rho_c = H^2/(2*X)`.
  - Integrator **Symplectic Velocity Verlet** dengan *adaptive sub-stepping* & *floating-origin camera-relative rendering*.
- **14 Modul Wahana Awal**: Rangka truss/pelat panas, kokpit EVA, reaktor RTG, panel surya, tangki es H2O, tangki LOX/LH2, thruster utama, RCS quad, laser las, laser tambang, sensor grav-optik, radiator, dan docking collar — menghitung ulang **massa**, **CoM**, **momen inersia**, **daya**, **torsi dorong**, dan **panas/kerusakan lokal**.
- **Semesta Seamless**: Bintang utama `SOL-X`, Stasiun `KPS-01`, sabuk asteroid es & mineral, asteroid spin kritis (`a_cent/g = 0.94`), raksasa gas bercincin dengan atmosfer *aerobraking*, bintang neutron dengan anomali tersembunyi, anomali/black hole `3X`, dan reruntuhan kuno.
- **Mode Survival & Kreatif (GOD Tools)**: Spawn objek, ubah spin `a_cent/g`, ubah konstanta `H` sektor, *time-warp* hingga `500x`.
- **3 Skenario Tantangan**: *Ambang Spin-Shedding*, *Ketapel Lensa & Anomali*, dan *Dead-Engine Capture (Aerobrake)*.
- **Audio Berbasis Vakum**: Hening di ruang hampa; getaran lambung frekuensi rendah saat thrust/tambang/benturan, desis katup RCS di kabin, dan alarm mendekati event horizon.

## Build & Verifikasi

```bash
# Jalankan unit test verifikasi rumus IEEE 754 float64
gradle testDebugUnitTest

# Build Debug APK
gradle assembleDebug
```

APK output berada di `app/build/outputs/apk/debug/app-debug.apk`.
