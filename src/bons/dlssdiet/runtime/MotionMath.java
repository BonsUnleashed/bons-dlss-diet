package bons.dlssdiet.runtime;

import org.joml.Matrix4d;
import org.joml.Matrix4dc;
import org.joml.Vector4d;

/**
 * The motion block the native input pass reads every frame (layout: runtime/native/bons_dlss.cpp, "The motion block"),
 * as pure matrix math with no Minecraft classes, so the offline test (MotionMathTest) checks exactly what the game
 * uses. Every matrix takes a pixel's CURRENT clip position (unjittered NDC x and y, NDC depth z, w = 1) to its clip
 * position in the PREVIOUS frame; the pass turns that into "previous uv - current uv", the motion DLSS wants.
 * Positions are camera-relative (world minus that frame's camera position), the way Minecraft renders.
 */
public final class MotionMath {
    public static final int HEADER_VEC4 = 32, BODY_VEC4 = 10, MAX_BODIES = 64;
    public static final int FLOATS = (HEADER_VEC4 + BODY_VEC4 * MAX_BODIES) * 4;
    public static final int K_STATIC = 0, K_SKY = 4, K_DH = 8, INV_VP = 12, K_HAND_R = 16, K_HAND_L = 20, INV_HAND = 24,
            ORIGIN_R = 28, ORIGIN_L = 29, PARAMS = 30, PARAMS2 = 31, BODIES = 32;
    public static final int FLAG_DH = 1, FLAG_HAND = 2;
    /** Oculus draws the first-person hand at depth 0.4375 .. 0.5625 (HandRenderer.DEPTH 0.125); the pack uses 0.56. */
    public static final float HAND_DEPTH_LIMIT = 0.56f;

    private MotionMath() {
    }

    /** A point that stays put in the world: prevProj * prevView * T(camera moved) * inverse(view * proj). */
    public static Matrix4d staticWorld(Matrix4dc prevProj, Matrix4dc prevView, double dx, double dy, double dz,
                                       Matrix4dc invViewProj) {
        return new Matrix4d(prevProj).mul(prevView).translate(dx, dy, dz).mul(invViewProj);
    }

    /** The sky: only the camera's rotation (and projection) changes, never its position. */
    public static Matrix4d sky(Matrix4dc prevProj, Matrix4dc prevView, Matrix4dc invViewProj) {
        return new Matrix4d(prevProj).mul(prevView).mul(invViewProj);
    }

    /**
     * A moving body: rel takes its current camera-relative positions to where the same points were, relative to the
     * previous frame's camera.
     */
    public static Matrix4d body(Matrix4dc prevProj, Matrix4dc prevView, Matrix4dc rel, Matrix4dc invViewProj) {
        return new Matrix4d(prevProj).mul(prevView).mul(rel).mul(invViewProj);
    }

    /**
     * An entity's rigid motion between two frames, camera-relative: its render origin moved from cur (relative to the
     * current camera) to prev (relative to the previous camera) and its model turned from yawCur to yawPrev (degrees as
     * the renderers use them: the model is rotated by Axis.YP(180 - yaw)).
     */
    public static Matrix4d entityRel(double cx, double cy, double cz, float yawCur, double px, double py, double pz,
                                     float yawPrev) {
        double turn = Math.toRadians((180.0 - yawPrev) - (180.0 - yawCur));
        return new Matrix4d().translation(px, py, pz).rotateY(turn).translate(-cx, -cy, -cz);
    }

    /**
     * A model drawn with a known pose (a held item): pose = model -> view space as drawn this frame (poseCur) and the
     * last one (posePrev: the last frame's view, camera position and animation); current clip -> previous clip.
     */
    public static Matrix4d posed(Matrix4dc prevProj, Matrix4dc posePrev, Matrix4dc poseCur, Matrix4dc invProj) {
        return new Matrix4d(prevProj).mul(posePrev).mul(new Matrix4d(poseCur).invert()).mul(invProj);
    }

    /** First-person hand: h = projection * modelView * pose of an arm; current hand NDC -> previous hand clip. */
    public static Matrix4d hand(Matrix4dc hCur, Matrix4dc hPrev) {
        return new Matrix4d(hPrev).mul(new Matrix4d(hCur).invert());
    }

    public static void putMat(float[] d, int vec4, Matrix4dc m) {
        int o = vec4 * 4;
        d[o] = (float) m.m00();
        d[o + 1] = (float) m.m01();
        d[o + 2] = (float) m.m02();
        d[o + 3] = (float) m.m03();
        d[o + 4] = (float) m.m10();
        d[o + 5] = (float) m.m11();
        d[o + 6] = (float) m.m12();
        d[o + 7] = (float) m.m13();
        d[o + 8] = (float) m.m20();
        d[o + 9] = (float) m.m21();
        d[o + 10] = (float) m.m22();
        d[o + 11] = (float) m.m23();
        d[o + 12] = (float) m.m30();
        d[o + 13] = (float) m.m31();
        d[o + 14] = (float) m.m32();
        d[o + 15] = (float) m.m33();
    }

    public static void putVec(float[] d, int vec4, double x, double y, double z, double w) {
        int o = vec4 * 4;
        d[o] = (float) x;
        d[o + 1] = (float) y;
        d[o + 2] = (float) z;
        d[o + 3] = (float) w;
    }

    /** The three rows of an affine matrix (world -> box space) as vec4s, the way the shader dots them. */
    public static void putRows(float[] d, int vec4, Matrix4dc m) {
        putVec(d, vec4, m.m00(), m.m10(), m.m20(), m.m30());
        putVec(d, vec4 + 1, m.m01(), m.m11(), m.m21(), m.m31());
        putVec(d, vec4 + 2, m.m02(), m.m12(), m.m22(), m.m32());
    }

    /**
     * Conservative screen rectangle (render pixels, GL orientation: origin bottom left) of a box given by its eight
     * camera-relative corners (box space -> camera-relative through toWorld), padded for the jitter. Returns false when
     * a corner is behind the camera: then the whole screen is the rectangle.
     */
    public static boolean rect(Matrix4dc viewProj, Matrix4dc toWorld, double x0, double y0, double z0, double x1, double y1,
                               double z1, int rw, int rh, float[] out4) {
        double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
        Vector4d v = new Vector4d();
        for (int i = 0; i < 8; i++) {
            v.set((i & 1) == 0 ? x0 : x1, (i & 2) == 0 ? y0 : y1, (i & 4) == 0 ? z0 : z1, 1.0);
            if (toWorld != null) {
                toWorld.transform(v);
            }
            viewProj.transform(v);
            if (v.w < 1.0e-4) {
                out4[0] = out4[1] = -1.0e9f;
                out4[2] = out4[3] = 1.0e9f;
                return false;
            }
            double sx = (v.x / v.w * 0.5 + 0.5) * rw, sy = (v.y / v.w * 0.5 + 0.5) * rh;
            minX = Math.min(minX, sx);
            minY = Math.min(minY, sy);
            maxX = Math.max(maxX, sx);
            maxY = Math.max(maxY, sy);
        }
        out4[0] = (float) (minX - 2.0);
        out4[1] = (float) (minY - 2.0);
        out4[2] = (float) (maxX + 2.0);
        out4[3] = (float) (maxY + 2.0);
        return true;
    }

    /** Whether a rectangle (GL pixels) touches the render target at all. */
    public static boolean onScreen(float[] r, int rw, int rh) {
        return r[2] >= 0 && r[0] <= rw && r[3] >= 0 && r[1] <= rh;
    }
}
