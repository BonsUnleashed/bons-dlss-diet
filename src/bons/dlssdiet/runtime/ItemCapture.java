package bons.dlssdiet.runtime;

import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.irisshaders.iris.shadows.ShadowRenderingState;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;

/**
 * Items held by living entities and drawn in the world pass, filled by the item mixins (render thread only): weapons and
 * tools in mobs' and other players' hands, things worn on heads, and the local player's own weapon while Better Combat
 * (PlayerAnimator's third-person-model first person) draws the player model instead of the vanilla hand. Per item the
 * pose its model was drawn with (ItemRenderer.renderModelLists: camera rotation and camera-relative position included,
 * the vertices are transformed by it on the CPU) and the model's bounds in that space, from its quads. Swinging arms move
 * these items far more than the rigid body around their holder, so each gets its own small box. Never the shadow pass
 * (another view) and never the first-person hand (HandCapture). Read and cleared by the DLSS dispatch (MotionFrame).
 * Custom-rendered items (BlockEntityWithoutLevelRenderer) have no quads to bound and keep their holder's motion.
 */
public final class ItemCapture {
    static final int MAX = 32;
    private static final int MAX_PASSES = 4;

    static final class Item {
        long key;   // entity id << 8 | display context << 3 | model pass: the same item in the next frame
        final Matrix4f pose = new Matrix4f();
        float x0, y0, z0, x1, y1, z1;
    }

    static final Item[] ITEMS = new Item[MAX];
    static int count;
    private static boolean active;
    private static long owner;
    private static int ownerContext, passes, level;
    private static final Map<BakedModel, float[]> BOUNDS = new WeakHashMap<>();
    private static final float[] NONE = new float[0];

    static {
        for (int i = 0; i < MAX; i++) {
            ITEMS[i] = new Item();
        }
    }

    private ItemCapture() {
    }

    /**
     * LevelRenderer.renderLevel began (LevelRendererMixin): the frame's world pass, the only place held items are taken
     * from. The outermost call starts a fresh list (nothing stale survives a frame whose DLSS dispatch did not run).
     */
    public static void levelBegin() {
        if (level++ == 0) {
            count = 0;
        }
    }

    public static void levelEnd() {
        if (level > 0) {
            level--;
        }
        active = false;
    }

    /**
     * ItemInHandRenderer.renderItem began for a held item that is not the first-person hand. Only inside renderLevel
     * (the inventory's player preview, HUD paper dolls and entity tooltips draw held items too, with GUI matrices and
     * after the frame's DLSS dispatch) and never in Oculus' shadow pass (the sun's view). Oculus' ENTITIES phase is no
     * test: it is set while the buffered entity vertices are drawn, not while the entities are built (rc3 never captured).
     */
    public static void begin(int entityId, int context) {
        active = level > 0 && DlssRuntime.itemCaptureWanted() && !ShadowRenderingState.areShadowsCurrentlyBeingRendered();
        if (active) {
            owner = ((long) entityId << 8) | ((long) (context & 31) << 3);
            ownerContext = context;
            passes = 0;
        }
    }

    public static void end() {
        active = false;
    }

    /**
     * ItemRenderer.render right after the item's display transform and translate(-0.5): the pose its model is drawn
     * with (Embeddium cancels renderModelLists itself, so the pose is taken in the caller). Only in the display context
     * of the renderItem call that began the capture: nothing else (a GUI item, say) can slip in.
     */
    public static void model(Matrix4fc pose, BakedModel model, int context) {
        if (!active || context != ownerContext || model == null || model.m_7521_()) {
            return;
        }
        float[] b = bounds(model);
        if (b.length == 0) {
            return;
        }
        if (passes > 0) {
            Item last = ITEMS[count - 1];
            if ((last.key & ~7L) == owner && last.pose.equals(pose, 1.0e-6f)) {
                // the same item in another layer / render type: one box around all of them
                last.x0 = Math.min(last.x0, b[0]);
                last.y0 = Math.min(last.y0, b[1]);
                last.z0 = Math.min(last.z0, b[2]);
                last.x1 = Math.max(last.x1, b[3]);
                last.y1 = Math.max(last.y1, b[4]);
                last.z1 = Math.max(last.z1, b[5]);
                return;
            }
        }
        if (passes >= MAX_PASSES || count >= MAX) {
            return;
        }
        Item it = ITEMS[count++];
        it.key = owner | passes++;
        it.pose.set(pose);
        it.x0 = b[0];
        it.y0 = b[1];
        it.z0 = b[2];
        it.x1 = b[3];
        it.y1 = b[4];
        it.z1 = b[5];
    }

    static void clear() {
        count = 0;
        active = false;
    }

    /**
     * The model's bounds in item model space (the unit cube the quads live in: x, y, z of every vertex, the way
     * renderModelLists draws them: every face direction and the unculled list, seed 42). Cached per baked model; models
     * are rebuilt on a resource reload, the weak map lets the old ones go.
     */
    private static float[] bounds(BakedModel model) {
        float[] b = BOUNDS.get(model);
        if (b != null) {
            return b;
        }
        b = NONE;
        try {
            float x0 = Float.MAX_VALUE, y0 = Float.MAX_VALUE, z0 = Float.MAX_VALUE;
            float x1 = -Float.MAX_VALUE, y1 = -Float.MAX_VALUE, z1 = -Float.MAX_VALUE;
            int vertices = 0;
            RandomSource random = RandomSource.m_216335_(42L);
            Direction[] dirs = Direction.values();
            for (int d = 0; d <= dirs.length; d++) {
                random.m_188584_(42L);
                List<BakedQuad> quads = model.m_213637_(null, d < dirs.length ? dirs[d] : null, random);
                for (BakedQuad q : quads) {
                    int[] v = q.m_111303_();
                    int stride = v.length / 4;
                    if (stride < 3) {
                        continue;
                    }
                    for (int i = 0; i < 4; i++) {
                        float x = Float.intBitsToFloat(v[i * stride]);
                        float y = Float.intBitsToFloat(v[i * stride + 1]);
                        float z = Float.intBitsToFloat(v[i * stride + 2]);
                        if (!(Float.isFinite(x) && Float.isFinite(y) && Float.isFinite(z))) {
                            continue;
                        }
                        x0 = Math.min(x0, x);
                        y0 = Math.min(y0, y);
                        z0 = Math.min(z0, z);
                        x1 = Math.max(x1, x);
                        y1 = Math.max(y1, y);
                        z1 = Math.max(z1, z);
                        vertices++;
                    }
                }
            }
            // a sane item: some vertices, within a few units of its cube (anything else: no box, its holder's motion)
            if (vertices > 0 && x0 > -4.0f && y0 > -4.0f && z0 > -4.0f && x1 < 5.0f && y1 < 5.0f && z1 < 5.0f) {
                b = new float[]{x0, y0, z0, x1, y1, z1};
            }
        } catch (RuntimeException e) {
            b = NONE;
        }
        if (BOUNDS.size() > 8192) {
            BOUNDS.clear();
        }
        BOUNDS.put(model, b);
        return b;
    }
}
