# Changelog

## 1.2.1 (29 December 2026)

- Faster start when several copies of Complementary are in the shaderpacks folder. 1.2.0 read every file of every Complementary Unbound pack three times in each start of the game, only to find the pack it is made for. With large packs that took seconds. 1.2.1 looks at the file names first and reads only that pack.
- The first check runs beside the start of the game instead of holding it up.
- Nothing else changed: the same DLSS, the same picture, the same settings and the same `+ DLSS` copy. There is nothing to do after the update.
- Same requirements as 1.2.0. Client only: Minecraft 1.20.1 Forge, Windows x64, NVIDIA RTX, Oculus 1.8.0, Embeddium and Complementary Unbound r5.7.1 with Euphoria Patches 1.8.6.

Tested: the old and the new version side by side on copies of our shaderpacks folder, with files edited, deleted and damaged in between. Both left the same files every time. One full start of a large modpack with DLSS on showed no new error. The picture did not change, so no frame rate was measured again; the table on the project page is from 1.1.0.

## 1.2.0 (23 October 2026)

- Reduces smearing on moving Valkyrien Skies ships, especially around lights while sailing at night. DLSS now receives motion for moving entities, ships, first-person hands and held items, including Better Combat weapon swings.
- Adds contrast-adaptive sharpening (RCAS) after DLSS and a more detailed texture mip level. Defaults: `sharpness=0.5`, `mip_bias=-1.0`. If foliage or distant textures shimmer, lower `sharpness` or move `mip_bias` closer to `0`.
- Tracks Distant Horizons projection changes when calculating motion.
- New settings in `config/bons_dlss_diet.properties`: `motion=full|camera|pack`, `motion_items=true|false`, `sharpening=rcas|pack|off`, `sharpness` and `mip_bias`. Reload the shader pack after changing them.
- Bundles the same NVIDIA DLSS 310.9.1 library as 1.1.0. Client only: Minecraft 1.20.1 Forge, Windows x64, NVIDIA RTX, Oculus 1.8.0, Embeddium and Complementary Unbound r5.7.1 with Euphoria Patches 1.8.6. Tested with Forge 47.4.28.

Testing: the RTX 3080 night-sailing comparison reproduced the 1.1.0 smear and showed a much clearer moving ship with 1.2.0. Some test sequences missed the capture-speed threshold, so this is not a claim that every formal benchmark passed. The installed 1.2.0 runtime also completed a normal play session without a DLSS error. Increased sharpening can make foliage shimmer more. The older FPS table on the project page describes 1.1.0; it is not a new 1.2.0 speed claim.

## 1.1.0 - 2026-10-16

- Runs NVIDIA DLSS itself. Everything is in one jar, NVIDIA's DLSS library included; no other upscaler mod is needed.
- Writes `<pack> + DLSS` from Complementary Unbound r5.7.1 + Euphoria Patches 1.8.6: render-size buffers and jitter before the upscale, camera motion vectors, DLSS in place of TAA and FXAA, full-resolution texture detail, depth of field focused on the scene centre, screen-space reflections that find nearby objects.
- 35 to 44 percent more frames per second than without DLSS on an RTX 3080 at 4K (DLSS Quality, preset K).
- Light: one GPU pass in, DLSS, one pass out; about 2 ms of GPU time for DLSS at 4K and well under 1 ms of the render thread per frame. No GPU timing queries unless the timing log is on.
- Switches Forge's early loading window off once DLSS has run (about 15 % more FPS with Embeddium on NVIDIA cards, from the next start); `forge_early_window=keep` leaves it.
- The `+ DLSS` copy compiles with the Euphoria Patcher mod's update notice present (the notice is left out of it).
- Settings in `config/bons_dlss_diet.properties`: mode (quality, balanced, performance, ultra_performance, dlaa, off) and DLSS preset.
- Without an RTX card, a current driver or 64-bit Windows, the pack runs without DLSS and the log says why.
