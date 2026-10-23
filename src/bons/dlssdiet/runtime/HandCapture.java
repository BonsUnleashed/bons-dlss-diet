package bons.dlssdiet.runtime;

import com.mojang.blaze3d.systems.RenderSystem;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;

/**
 * What the first-person hand was drawn with this frame, filled by the hand mixins while Oculus' HandRenderer runs
 * ItemInHandRenderer.renderHandsWithItems (render thread only): the hand projection (Oculus' depth-squeezed one) and
 * model-view, per arm the pose its item or bare arm was drawn with (vertices are transformed by it on the CPU: view
 * bobbing, the hand's lag behind the camera, swing / equip / use animations), and the shared pose both arms start from
 * (bobbing and lag only: what other mods' first-person renderers, such as guns, are handed). Read and cleared by the
 * DLSS dispatch of the same frame (MotionFrame). Oculus draws the hand twice a frame (solid, translucent): same values.
 */
public final class HandCapture {
    public static final int RIGHT = 0, LEFT = 1;
    static final Matrix4f PROJ = new Matrix4f(), MODEL_VIEW = new Matrix4f(), SHARED = new Matrix4f();
    static final Matrix4f[] POSE = {new Matrix4f(), new Matrix4f()};
    static final boolean[] HAS_POSE = new boolean[2];
    static boolean drawn, hasShared;

    private HandCapture() {
    }

    /** renderHandsWithItems began: the projection and model-view the hand is drawn with. */
    public static void begin() {
        if (!DlssRuntime.handCaptureWanted()) {
            return;
        }
        PROJ.set(RenderSystem.getProjectionMatrix());
        MODEL_VIEW.set(RenderSystem.getModelViewMatrix());
        drawn = true;
    }

    /** The pose both arms start from (right before each hand is handed to Forge's first-person hand event). */
    public static void shared(Matrix4fc pose) {
        if (drawn) {
            SHARED.set(pose);
            hasShared = true;
        }
    }

    /** The pose an arm's item (or the bare arm) is drawn with. */
    public static void pose(int side, Matrix4fc pose) {
        if (drawn) {
            POSE[side].set(pose);
            HAS_POSE[side] = true;
        }
    }

    static void clear() {
        drawn = hasShared = false;
        HAS_POSE[RIGHT] = HAS_POSE[LEFT] = false;
    }
}
