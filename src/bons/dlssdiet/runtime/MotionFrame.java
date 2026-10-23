package bons.dlssdiet.runtime;

import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import net.irisshaders.iris.uniforms.CapturedRenderingState;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4d;
import org.joml.Matrix4dc;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3d;

/**
 * Builds the frame's motion block (MotionMath) at the DLSS dispatch, render thread: the camera's projection and
 * view of this frame and the last one (Oculus' captured gbufferProjection / gbufferModelView, which already hold view
 * bobbing), the camera position, Distant Horizons' projection, the first-person hand (HandCapture), and every entity and
 * Valkyrien Skies ship that moved since the last frame, as a rigid body: its render origin and model yaw (entities) or
 * its render transform (ships) now and in the previous frame; held items (ItemCapture) as small boxes with the pose they
 * were drawn with. Bodies are tested per pixel in the native pass, smallest first; anything else keeps the static-world
 * motion, as before. SRG names (compiled against the SRG client jar): Minecraft m_91087_,
 * level f_91073_, gameRenderer f_91063_, getMainCamera m_109153_, getPosition m_90583_, isDetached m_90594_, getEntity
 * m_90592_, getFrameTime m_91296_, entitiesForRendering m_104735_, Entity isRemoved m_213877_, getX/Y/Z
 * m_20185_/m_20186_/m_20189_, xOld/yOld/zOld f_19790_/f_19791_/f_19792_, yRotO f_19859_, getYRot m_146908_, getId
 * m_19879_, getBoundingBoxForCulling m_6921_, LivingEntity yBodyRot f_20883_, yBodyRotO f_20884_, AABB min/max
 * f_82288_-f_82293_, Vec3 x/y/z f_82479_-f_82481_.
 */
final class MotionFrame {
    private static final double ENTITY_RANGE = 128.0;   // blocks; farther entities are a few pixels at most
    private static final double TELEPORT = 12.0;        // blocks between two frames: a teleport, not motion
    private static final double SIDE_PAD = 0.12, TOP_PAD = 0.12, FOOT_LIFT = 0.03;   // box around an entity's model
    private static final double ITEM_RANGE = 48.0, ITEM_PAD = 0.03;   // held items: farther ones are a few pixels; pad (blocks)

    final ByteBuffer buffer = ByteBuffer.allocateDirect(MotionMath.FLOATS * 4).order(ByteOrder.nativeOrder());
    private final FloatBuffer floats = buffer.asFloatBuffer();
    private final float[] d = new float[MotionMath.FLOATS];

    private boolean havePrev;
    private final Matrix4d prevProj = new Matrix4d(), prevView = new Matrix4d(), prevDhProj = new Matrix4d();
    private boolean prevDh;
    private double pcx, pcy, pcz;
    private final Matrix4d[] prevHand = {new Matrix4d(), new Matrix4d()};
    private final int[] prevHandKind = new int[2];   // 0 none, 1 shared pose, 2 the arm's own pose
    private Int2ObjectOpenHashMap<double[]> prevEnt = new Int2ObjectOpenHashMap<>(), curEnt = new Int2ObjectOpenHashMap<>();
    private Long2ObjectOpenHashMap<Matrix4d> prevShip = new Long2ObjectOpenHashMap<>(), curShip = new Long2ObjectOpenHashMap<>();
    private Long2ObjectOpenHashMap<Matrix4d> prevItem = new Long2ObjectOpenHashMap<>(), curItem = new Long2ObjectOpenHashMap<>();
    private final ArrayList<Body> bodies = new ArrayList<>();

    // what the last frame held (for the debug log)
    int lastBodies, lastShips, lastItems;
    boolean lastHand, lastDh;

    private static final class Body {
        Matrix4d toBox;            // camera-relative -> box space (null: the box is camera-relative itself)
        double x0, y0, z0, x1, y1, z1;
        Matrix4d k;
        final float[] rect = new float[4];
        double volume, dist2;
    }

    void reset() {
        havePrev = false;
    }

    /**
     * Fills the block for this frame (jitter in render pixels as handed to DLSS) and returns the number of floats to
     * upload; 0 = no camera matrices (the pass then uses the pack's own vectors this frame).
     */
    int build(Minecraft mc, float jx, float jy, int rw, int rh, boolean reset, Matrix4fc dhProjection, DietConfig cfg) {
        Matrix4fc pF = CapturedRenderingState.INSTANCE.getGbufferProjection();
        Matrix4fc vF = CapturedRenderingState.INSTANCE.getGbufferModelView();
        ClientLevel level = mc.f_91073_;
        if (pF == null || vF == null || level == null) {
            havePrev = false;
            HandCapture.clear();
            ItemCapture.clear();
            return 0;
        }
        Arrays.fill(d, 0.0f);
        Matrix4d proj = new Matrix4d(pF), view = new Matrix4d(vF);
        Camera camera = mc.f_91063_.m_109153_();
        Vec3 cp = camera.m_90583_();
        double cx = cp.f_82479_, cy = cp.f_82480_, cz = cp.f_82481_;
        if (!havePrev || reset) {
            prevProj.set(proj);
            prevView.set(view);
            pcx = cx;
            pcy = cy;
            pcz = cz;
            prevDh = false;
            prevHandKind[0] = prevHandKind[1] = 0;
            // both halves of each swap pair: after the swap below "prev" must be empty
            prevEnt.clear();
            curEnt.clear();
            prevShip.clear();
            curShip.clear();
            prevItem.clear();
            curItem.clear();
        }
        Matrix4d viewProj = new Matrix4d(proj).mul(view);
        Matrix4d invVP = new Matrix4d(viewProj).invert();
        double dx = cx - pcx, dy = cy - pcy, dz = cz - pcz;
        MotionMath.putMat(d, MotionMath.K_STATIC, MotionMath.staticWorld(prevProj, prevView, dx, dy, dz, invVP));
        MotionMath.putMat(d, MotionMath.K_SKY, MotionMath.sky(prevProj, prevView, invVP));
        MotionMath.putMat(d, MotionMath.INV_VP, invVP);
        int flags = 0;

        // Distant Horizons' LODs: their own projection (other near/far), tracked from the last frame like the main one
        // (the pack's vectors reused the CURRENT one for the previous frame: wrong whenever view bobbing or the FOV moved)
        lastDh = dhProjection != null;
        if (dhProjection != null) {
            Matrix4d dh = new Matrix4d(dhProjection);
            Matrix4d invDhVP = new Matrix4d(dh).mul(view).invert();
            MotionMath.putMat(d, MotionMath.K_DH, MotionMath.staticWorld(prevDh ? prevDhProj : dh, prevView, dx, dy, dz, invDhVP));
            prevDhProj.set(dh);
            prevDh = true;
            flags |= MotionMath.FLAG_DH;
        } else {
            prevDh = false;
        }

        // the first-person hand: each arm's pose change; the shared pose (bobbing + lag) when no arm pose was seen
        lastHand = false;
        if (cfg.motionHand && HandCapture.drawn) {
            Matrix4d pm = new Matrix4d(HandCapture.PROJ).mul(new Matrix4d(HandCapture.MODEL_VIEW));
            MotionMath.putMat(d, MotionMath.INV_HAND, new Matrix4d(pm).invert());
            boolean any = HandCapture.HAS_POSE[0] || HandCapture.HAS_POSE[1];
            for (int side = 0; side < 2; side++) {
                Matrix4f pose;
                int kind;
                if (any) {
                    pose = HandCapture.HAS_POSE[side] ? HandCapture.POSE[side] : null;
                    kind = 2;
                } else {
                    pose = side == HandCapture.RIGHT && HandCapture.hasShared ? HandCapture.SHARED : null;
                    kind = 1;
                }
                if (pose == null) {
                    prevHandKind[side] = 0;
                    continue;
                }
                Matrix4d h = new Matrix4d(pm).mul(new Matrix4d(pose));
                Matrix4d k = prevHandKind[side] == kind ? MotionMath.hand(h, prevHand[side]) : new Matrix4d();
                MotionMath.putMat(d, side == HandCapture.RIGHT ? MotionMath.K_HAND_R : MotionMath.K_HAND_L, k);
                MotionMath.putVec(d, MotionMath.ORIGIN_R + side, pose.m30(), pose.m31(), pose.m32(), 1.0);
                prevHand[side].set(h);
                prevHandKind[side] = kind;
                lastHand = true;
            }
            if (lastHand) {
                flags |= MotionMath.FLAG_HAND;
            }
        } else {
            prevHandKind[0] = prevHandKind[1] = 0;
        }
        HandCapture.clear();

        // moving bodies
        bodies.clear();
        Int2ObjectOpenHashMap<double[]> swapE = prevEnt;
        prevEnt = curEnt;
        curEnt = swapE;
        curEnt.clear();
        Long2ObjectOpenHashMap<Matrix4d> swapS = prevShip;
        prevShip = curShip;
        curShip = swapS;
        curShip.clear();
        Long2ObjectOpenHashMap<Matrix4d> swapI = prevItem;
        prevItem = curItem;
        curItem = swapI;
        curItem.clear();
        // (prevEnt / prevShip / prevItem now hold the last frame's states, curEnt / curShip / curItem this frame's)
        if (cfg.motionEntities) {
            entities(mc, level, camera, cx, cy, cz, viewProj, invVP, rw, rh);
        }
        lastShips = 0;
        if (cfg.motionShips) {
            final double fcx = cx, fcy = cy, fcz = cz;
            VsShips.forEach(level, s -> ship(s, fcx, fcy, fcz, viewProj, invVP, rw, rh));
        }
        lastItems = 0;
        if (cfg.motionItems) {
            items(proj, view, viewProj, cx, cy, cz, rw, rh);
        }
        ItemCapture.clear();
        int n = writeBodies();
        lastBodies = n;

        int p = MotionMath.PARAMS * 4;
        d[p] = 2.0f * jx / rw;      // the pack's jitter SRJitterOffset = (jx, -jy) render px, as an NDC offset
        d[p + 1] = -2.0f * jy / rh;
        d[p + 2] = n;
        d[p + 3] = flags;
        d[MotionMath.PARAMS2 * 4] = MotionMath.HAND_DEPTH_LIMIT;

        prevProj.set(proj);
        prevView.set(view);
        pcx = cx;
        pcy = cy;
        pcz = cz;
        havePrev = true;
        int count = (MotionMath.HEADER_VEC4 + MotionMath.BODY_VEC4 * n) * 4;
        floats.clear();
        floats.put(d, 0, count);
        return count;
    }

    private void entities(Minecraft mc, ClientLevel level, Camera camera, double cx, double cy, double cz, Matrix4d viewProj,
                          Matrix4d invVP, int rw, int rh) {
        float partial = mc.m_91296_();
        Entity viewer = camera.m_90592_();
        boolean firstPerson = !camera.m_90594_();
        double range2 = ENTITY_RANGE * ENTITY_RANGE;
        for (Entity e : level.m_104735_()) {
            if (e == null || e.m_213877_() || (firstPerson && e == viewer)) {
                continue;
            }
            double ex = e.m_20185_(), ey = e.m_20186_(), ez = e.m_20189_();
            double rx = ex - cx, ry = ey - cy, rz = ez - cz;
            if (rx * rx + ry * ry + rz * rz > range2) {
                continue;
            }
            // where the renderers draw it this frame (LevelRenderer.renderEntity / LivingEntityRenderer.render). Living
            // entities turn by their body yaw (LivingEntityRenderer, GeckoLib); other entities move only: their drawn
            // rotation is not reliably yRot (Create contraptions, aircraft and other vehicles use their own fields)
            double px = e.f_19790_ + (ex - e.f_19790_) * partial;
            double py = e.f_19791_ + (ey - e.f_19791_) * partial;
            double pz = e.f_19792_ + (ez - e.f_19792_) * partial;
            float yaw = e instanceof LivingEntity le ? rotLerp(partial, le.f_20884_, le.f_20883_) : 0.0f;
            int id = e.m_19879_();
            curEnt.put(id, new double[]{px, py, pz, yaw});
            double[] was = prevEnt.get(id);
            if (was == null) {
                continue;   // first frame we see it: its motion is known from the next frame on
            }
            double mx = px - was[0], my = py - was[1], mz = pz - was[2];
            float turn = wrapDegrees(yaw - (float) was[3]);
            double move2 = mx * mx + my * my + mz * mz;
            if (move2 > TELEPORT * TELEPORT || (move2 < 1.0e-12 && Math.abs(turn) < 1.0e-3f)) {
                continue;
            }
            AABB bb = e.m_6921_();
            double ox = px - ex - cx, oy = py - ey - cy, oz = pz - ez - cz;   // tick-position box -> render position, camera-relative
            Body b = new Body();
            b.x0 = bb.f_82288_ + ox - SIDE_PAD;
            b.y0 = bb.f_82289_ + oy + FOOT_LIFT;
            b.z0 = bb.f_82290_ + oz - SIDE_PAD;
            b.x1 = bb.f_82291_ + ox + SIDE_PAD;
            b.y1 = bb.f_82292_ + oy + TOP_PAD;
            b.z1 = bb.f_82293_ + oz + SIDE_PAD;
            if (!(b.x1 > b.x0 && b.y1 > b.y0 && b.z1 > b.z0)) {
                continue;
            }
            Matrix4d rel = MotionMath.entityRel(px - cx, py - cy, pz - cz, yaw, was[0] - pcx, was[1] - pcy, was[2] - pcz,
                    yaw - turn);
            MotionMath.rect(viewProj, null, b.x0, b.y0, b.z0, b.x1, b.y1, b.z1, rw, rh, b.rect);
            if (!MotionMath.onScreen(b.rect, rw, rh)) {
                continue;
            }
            b.k = MotionMath.body(prevProj, prevView, rel, invVP);
            b.volume = (b.x1 - b.x0) * (b.y1 - b.y0) * (b.z1 - b.z0);
            b.dist2 = rx * rx + ry * ry + rz * rz;
            bodies.add(b);
        }
    }

    private void ship(VsShips.Ship s, double cx, double cy, double cz, Matrix4d viewProj, Matrix4d invVP, int rw, int rh) {
        Matrix4d s2w = new Matrix4d(s.shipToWorld());
        curShip.put(s.id(), s2w);
        Matrix4d was = prevShip.get(s.id());
        if (was == null || same(was, s2w)) {
            return;
        }
        Matrix4d w2s = new Matrix4d(s2w).invert();
        // camera-relative now -> world -> ship -> world as last frame -> relative to last frame's camera
        Matrix4d rel = new Matrix4d().translation(-pcx, -pcy, -pcz).mul(was).mul(w2s).translate(cx, cy, cz);
        double mx = (s.minX() + s.maxX()) * 0.5, my = (s.minY() + s.maxY()) * 0.5, mz = (s.minZ() + s.maxZ()) * 0.5;
        Body b = new Body();
        b.toBox = new Matrix4d().translation(-mx, -my, -mz).mul(w2s).translate(cx, cy, cz);
        b.x0 = s.minX() - mx - 0.05;
        b.y0 = s.minY() - my - 0.05;
        b.z0 = s.minZ() - mz - 0.05;
        b.x1 = s.maxX() - mx + 0.05;
        b.y1 = s.maxY() - my + 0.05;
        b.z1 = s.maxZ() - mz + 0.05;
        MotionMath.rect(viewProj, new Matrix4d(b.toBox).invert(), b.x0, b.y0, b.z0, b.x1, b.y1, b.z1, rw, rh, b.rect);
        if (!MotionMath.onScreen(b.rect, rw, rh)) {
            return;
        }
        b.k = MotionMath.body(prevProj, prevView, rel, invVP);
        b.volume = (b.x1 - b.x0) * (b.y1 - b.y0) * (b.z1 - b.z0);
        Vector3d centre = s2w.transformPosition(new Vector3d(mx, my, mz));   // the box centre in the world
        double wx = centre.x - cx, wy = centre.y - cy, wz = centre.z - cz;
        b.dist2 = wx * wx + wy * wy + wz * wz;
        bodies.add(b);
        lastShips++;
    }

    /**
     * Held items (ItemCapture): each its own small box in its model space, moving with the pose it was drawn with, so a
     * swinging weapon carries its swing (the holder's rigid box only knows its walk and turn). Items that stayed put in
     * the world are left to the static world.
     */
    private void items(Matrix4d proj, Matrix4d view, Matrix4d viewProj, double cx, double cy, double cz, int rw, int rh) {
        Matrix4d invView = new Matrix4d(view).invert();
        Matrix4d invProj = new Matrix4d(proj).invert();
        Matrix4d prevInvView = null;
        for (int i = 0; i < ItemCapture.count; i++) {
            ItemCapture.Item it = ItemCapture.ITEMS[i];
            Matrix4d pose = new Matrix4d(it.pose);
            Matrix4d toWorld = new Matrix4d(invView).mul(pose);   // model -> camera-relative world
            double scale = Math.cbrt(Math.abs(toWorld.determinant3x3()));
            double wx = toWorld.m30(), wy = toWorld.m31(), wz = toWorld.m32();
            double dist2 = wx * wx + wy * wy + wz * wz;
            if (!(scale > 1.0e-4 && scale < 1.0e3) || dist2 > ITEM_RANGE * ITEM_RANGE) {
                continue;
            }
            curItem.put(it.key, pose);
            Matrix4d was = prevItem.get(it.key);
            if (was == null) {
                continue;   // first frame we see it: its motion is known from the next frame on
            }
            if (prevInvView == null) {
                prevInvView = new Matrix4d(prevView).invert();
            }
            // the same model point in the world now and last frame: still (static world is right) or teleported (none)
            Matrix4d wasWorld = new Matrix4d(prevInvView).mul(was);
            double mx = (wasWorld.m30() + pcx) - (wx + cx), my = (wasWorld.m31() + pcy) - (wy + cy), mz = (wasWorld.m32() + pcz) - (wz + cz);
            double move2 = mx * mx + my * my + mz * mz;
            if (move2 > TELEPORT * TELEPORT || (move2 < 1.0e-8 && sameRotation(wasWorld, toWorld))) {
                continue;
            }
            double pad = ITEM_PAD / scale;
            Body b = new Body();
            b.toBox = new Matrix4d(toWorld).invert();
            b.x0 = it.x0 - pad;
            b.y0 = it.y0 - pad;
            b.z0 = it.z0 - pad;
            b.x1 = it.x1 + pad;
            b.y1 = it.y1 + pad;
            b.z1 = it.z1 + pad;
            MotionMath.rect(viewProj, toWorld, b.x0, b.y0, b.z0, b.x1, b.y1, b.z1, rw, rh, b.rect);
            if (!MotionMath.onScreen(b.rect, rw, rh)) {
                continue;
            }
            b.k = MotionMath.posed(prevProj, was, pose, invProj);
            b.volume = (b.x1 - b.x0) * (b.y1 - b.y0) * (b.z1 - b.z0) * scale * scale * scale;
            b.dist2 = dist2;
            bodies.add(b);
            lastItems++;
        }
        if (lastItems > 0 && !itemsLogged) {
            itemsLogged = true;   // once per session: the item path runs (mixins applied, world pass recognised)
            DlssRuntime.LOG.info("Bons DLSS Diet: held items get their own motion ({} this frame)", lastItems);
        }
    }

    private static boolean itemsLogged;

    private static boolean sameRotation(Matrix4dc a, Matrix4dc b) {
        return Math.abs(a.m00() - b.m00()) < 1e-5 && Math.abs(a.m01() - b.m01()) < 1e-5 && Math.abs(a.m02() - b.m02()) < 1e-5
                && Math.abs(a.m10() - b.m10()) < 1e-5 && Math.abs(a.m11() - b.m11()) < 1e-5 && Math.abs(a.m12() - b.m12()) < 1e-5
                && Math.abs(a.m20() - b.m20()) < 1e-5 && Math.abs(a.m21() - b.m21()) < 1e-5 && Math.abs(a.m22() - b.m22()) < 1e-5;
    }

    /** The nearest MAX_BODIES moving bodies, written smallest first (an entity standing on a ship wins its pixels). */
    private int writeBodies() {
        if (bodies.size() > MotionMath.MAX_BODIES) {
            bodies.sort(Comparator.comparingDouble(b -> b.dist2));
            bodies.subList(MotionMath.MAX_BODIES, bodies.size()).clear();
        }
        bodies.sort(Comparator.comparingDouble(b -> b.volume));
        Matrix4d identity = new Matrix4d();
        for (int i = 0; i < bodies.size(); i++) {
            Body b = bodies.get(i);
            int o = MotionMath.BODIES + i * MotionMath.BODY_VEC4;
            MotionMath.putRows(d, o, b.toBox != null ? b.toBox : identity);
            MotionMath.putVec(d, o + 3, b.x0, b.y0, b.z0, 0.0);
            MotionMath.putVec(d, o + 4, b.x1, b.y1, b.z1, 0.0);
            MotionMath.putMat(d, o + 5, b.k);
            MotionMath.putVec(d, o + 9, b.rect[0], b.rect[1], b.rect[2], b.rect[3]);
        }
        return bodies.size();
    }

    private static boolean same(Matrix4dc a, Matrix4dc b) {
        return Math.abs(a.m00() - b.m00()) < 1e-9 && Math.abs(a.m01() - b.m01()) < 1e-9 && Math.abs(a.m02() - b.m02()) < 1e-9
                && Math.abs(a.m10() - b.m10()) < 1e-9 && Math.abs(a.m11() - b.m11()) < 1e-9 && Math.abs(a.m12() - b.m12()) < 1e-9
                && Math.abs(a.m20() - b.m20()) < 1e-9 && Math.abs(a.m21() - b.m21()) < 1e-9 && Math.abs(a.m22() - b.m22()) < 1e-9
                && Math.abs(a.m30() - b.m30()) < 1e-7 && Math.abs(a.m31() - b.m31()) < 1e-7 && Math.abs(a.m32() - b.m32()) < 1e-7;
    }

    static float wrapDegrees(float deg) {
        float f = deg % 360.0f;
        if (f >= 180.0f) {
            f -= 360.0f;
        }
        if (f < -180.0f) {
            f += 360.0f;
        }
        return f;
    }

    static float rotLerp(float t, float a, float b) {
        return a + t * wrapDegrees(b - a);
    }
}
