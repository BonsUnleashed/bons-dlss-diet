package bons.dlssdiet.runtime;

import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Properties;

/**
 * config/bons_dlss_diet.properties (written with defaults when missing, plain UTF-8, no BOM). Read when a shader pack
 * loads, so a change applies at the next shader reload (shader pack screen, or the reload key).
 */
public final class DietConfig {
    /** DLSS quality modes: render scale, NGX PerfQuality value. */
    public enum Mode {
        QUALITY(1.0f / 1.5f, 2), BALANCED(0.58f, 1), PERFORMANCE(0.5f, 0), ULTRA_PERFORMANCE(1.0f / 3.0f, 3),
        DLAA(1.0f, 5), OFF(1.0f, -1);

        public final float scale;
        public final int ngxValue;

        Mode(float scale, int ngxValue) {
            this.scale = scale;
            this.ngxValue = ngxValue;
        }
    }

    static final String DEFAULTS = "# Bons DLSS Diet\n"
            + "# mode: quality (render at 67 %), balanced (58 %), performance (50 %), ultra_performance (33 %),\n"
            + "#       dlaa (full resolution, DLSS anti-aliasing only) or off\n"
            + "mode=quality\n"
            + "# DLSS preset: K (default: best image), J, L, M, or default (NVIDIA's choice per mode)\n"
            + "preset=K\n"
            + "# runtime: auto (DLSS on supported NVIDIA cards) or off\n"
            + "runtime=auto\n"
            + "# folder holding NVIDIA's nvngx_dlss.dll; empty = config/bons_dlss_diet, then the copy inside the mod\n"
            + "dlss_dll_dir=\n"
            + "# log the GPU time of the DLSS passes every N seconds (0 = off)\n"
            + "timing_log_seconds=0\n"
            + "# give DLSS the depth of Distant Horizons' LODs too (true/false)\n"
            + "dh_depth=false\n"
            + "# motion vectors DLSS gets: full (camera + moving mobs, players, items, vehicles, Valkyrien Skies ships and\n"
            + "# your first-person hand), camera (the camera only, like 1.1.0 but exact), pack (the shader pack's own)\n"
            + "motion=full\n"
            + "# sharpening of the DLSS image: rcas (contrast adaptive: crisp, no halos), pack (the shader pack's own) or off\n"
            + "sharpening=rcas\n"
            + "# rcas strength from 0.0 (light) to 1.0 (strongest)\n"
            + "sharpness=0.5\n"
            + "# texture detail: mip bias added to log2(render / screen size); NVIDIA's DLSS guide recommends -1.0\n"
            + "# (closer to 0 = softer distant textures with less shimmer)\n"
            + "mip_bias=-1.0\n"
            + "# OpenGL <-> Vulkan hand-off: strict (ownership transfers every frame) or lean (images stay in one layout)\n"
            + "interop=strict\n"
            + "# Forge's early loading window costs about 15 % FPS with Embeddium on NVIDIA cards (it opens the OpenGL\n"
            + "# context before Embeddium's driver workaround can apply). off: once DLSS runs, this mod switches it off in\n"
            + "# config/fml.toml (earlyWindowControl), from the next start on. keep: leave it as it is\n"
            + "forge_early_window=off\n";

    public final Mode mode;
    public final int preset;
    public final String presetName;
    public final boolean runtimeEnabled;
    public final String dlssDllDir;
    public final int timingLogSeconds;
    public final boolean dhDepth;
    public final boolean leanInterop;
    public final boolean earlyWindowOff;
    /** 0 = the pack's own motion vectors, 1 = ours (camera, LODs, bodies, hand), 2 = ours + statistics (motion_debug) */
    public final int motionMode;
    public final boolean motionEntities, motionShips, motionHand, motionItems;
    /** RCAS strength exp2(-stops) for the native output pass, 0 = no RCAS */
    public final float rcas;
    /** the pack's own sharpening share (SR_SHARPEN_MULT), null = the pack's default */
    public final String packSharpen;
    /** SR_MIP_BIAS_EXTRA for the pack, null = the pack's default */
    public final String mipBias;

    private DietConfig(Properties p) {
        dhDepth = "true".equalsIgnoreCase(p.getProperty("dh_depth", "false").trim());
        leanInterop = "lean".equalsIgnoreCase(p.getProperty("interop", "strict").trim());
        earlyWindowOff = !"keep".equalsIgnoreCase(p.getProperty("forge_early_window", "off").trim());
        String motion = p.getProperty("motion", "full").trim().toLowerCase(Locale.ROOT);
        boolean debug = "true".equalsIgnoreCase(p.getProperty("motion_debug", "false").trim());
        boolean pack = motion.equals("pack");
        motionMode = pack ? 0 : debug ? 2 : 1;
        boolean full = !pack && !motion.equals("camera");
        motionEntities = full && !"false".equalsIgnoreCase(p.getProperty("motion_entities", "true").trim());
        motionShips = full && !"false".equalsIgnoreCase(p.getProperty("motion_ships", "true").trim());
        motionHand = full && !"false".equalsIgnoreCase(p.getProperty("motion_hand", "true").trim());
        // held items as their own boxes (swinging weapons, Better Combat's first-person player model)
        motionItems = full && !"false".equalsIgnoreCase(p.getProperty("motion_items", "true").trim());
        String sharpening = p.getProperty("sharpening", "rcas").trim().toLowerCase(Locale.ROOT);
        float sharpness = number(p.getProperty("sharpness", "0.5"), 0.5f, 0.0f, 1.0f);
        if (sharpening.equals("pack")) {
            rcas = 0.0f;
            packSharpen = null;
        } else if (sharpening.equals("off")) {
            rcas = 0.0f;
            packSharpen = "0.0";
        } else {
            // FSR's mapping: strength 1 = 0 stops (the most), 0 = 2 stops
            rcas = (float) Math.pow(2.0, -2.0 * (1.0 - sharpness));
            packSharpen = "0.0";
        }
        String bias = p.getProperty("mip_bias", "-1.0").trim();
        mipBias = bias.equalsIgnoreCase("pack") ? null : Float.toString(number(bias, -1.0f, -3.0f, 1.0f));
        Mode m;
        try {
            m = Mode.valueOf(p.getProperty("mode", "quality").trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            m = Mode.QUALITY;
        }
        mode = m;
        String pr = p.getProperty("preset", "K").trim().toUpperCase(Locale.ROOT);
        presetName = pr.isEmpty() ? "DEFAULT" : pr;
        preset = switch (presetName) {
            case "J" -> 10;
            case "K" -> 11;
            case "L" -> 12;
            case "M" -> 13;
            case "F" -> 6;
            default -> 0;
        };
        runtimeEnabled = !"off".equalsIgnoreCase(p.getProperty("runtime", "auto").trim());
        dlssDllDir = p.getProperty("dlss_dll_dir", "").trim();
        int t;
        try {
            t = Integer.parseInt(p.getProperty("timing_log_seconds", "0").trim());
        } catch (NumberFormatException e) {
            t = 0;
        }
        timingLogSeconds = Math.max(0, t);
    }

    private static float number(String s, float fallback, float min, float max) {
        try {
            float v = Float.parseFloat(s.trim());
            return Float.isFinite(v) ? Math.max(min, Math.min(max, v)) : fallback;
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    public static DietConfig load(Path file) {
        Properties p = new Properties();
        try {
            if (!Files.isRegularFile(file)) {
                Files.createDirectories(file.getParent());
                Files.writeString(file, DEFAULTS, StandardCharsets.UTF_8);
            }
            String text = Files.readString(file, StandardCharsets.UTF_8);
            if (!text.isEmpty() && text.charAt(0) == '﻿') {
                text = text.substring(1);
            }
            p.load(new StringReader(text));
        } catch (IOException e) {
            DlssRuntime.LOG.warn("Bons DLSS Diet: could not read {} ({}), using defaults", file, e.toString());
        }
        return new DietConfig(p);
    }
}
