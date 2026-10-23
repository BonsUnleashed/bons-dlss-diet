package bons.dlssdiet.runtime;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.function.Consumer;
import net.minecraft.client.multiplayer.ClientLevel;
import org.joml.Matrix4dc;

/**
 * Valkyrien Skies ships as moving bodies, read through reflection so the mod has no Valkyrien Skies dependency
 * (VS 2.4.11 API, javap 2026-10-21): VSGameUtilsKt.getShipObjectWorld(ClientLevel).getLoadedShips() -> ClientShip;
 * getRenderTransform().getShipToWorld() is the transform the ship is drawn with this frame, getShipAABB() its block box
 * in ship space (inclusive block coordinates), getId() a stable key. Any failure switches ship bodies off for the session.
 */
final class VsShips {
    /** One ship this frame: its id, ship-to-world matrix and block box (ship space, exclusive max). */
    record Ship(long id, Matrix4dc shipToWorld, double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
    }

    private static boolean tried, ok;
    private static MethodHandle shipWorld, loadedShips, renderTransform, shipToWorld, shipAabb, shipId;
    private static MethodHandle aMinX, aMinY, aMinZ, aMaxX, aMaxY, aMaxZ;

    private VsShips() {
    }

    private static boolean init() {
        if (tried) {
            return ok;
        }
        tried = true;
        try {
            ClassLoader cl = VsShips.class.getClassLoader();
            Class<?> utils = Class.forName("org.valkyrienskies.mod.common.VSGameUtilsKt", false, cl);
            Class<?> world = Class.forName("org.valkyrienskies.core.internal.world.VsiClientShipWorld", false, cl);
            Class<?> client = Class.forName("org.valkyrienskies.core.api.ships.ClientShip", false, cl);
            Class<?> ship = Class.forName("org.valkyrienskies.core.api.ships.Ship", false, cl);
            Class<?> transform = Class.forName("org.valkyrienskies.core.api.ships.properties.ShipTransform", false, cl);
            Class<?> aabbi = Class.forName("org.joml.primitives.AABBic", false, cl);
            MethodHandles.Lookup l = MethodHandles.publicLookup();
            shipWorld = l.findStatic(utils, "getShipObjectWorld", MethodType.methodType(world, ClientLevel.class));
            loadedShips = l.findVirtual(world, "getLoadedShips",
                    MethodType.methodType(Class.forName("org.valkyrienskies.core.internal.ships.VsiQueryableShipData", false, cl)));
            renderTransform = l.findVirtual(client, "getRenderTransform", MethodType.methodType(transform));
            shipToWorld = l.findVirtual(transform, "getShipToWorld", MethodType.methodType(Matrix4dc.class));
            shipAabb = l.findVirtual(ship, "getShipAABB", MethodType.methodType(aabbi));
            shipId = l.findVirtual(ship, "getId", MethodType.methodType(long.class));
            aMinX = l.findVirtual(aabbi, "minX", MethodType.methodType(int.class));
            aMinY = l.findVirtual(aabbi, "minY", MethodType.methodType(int.class));
            aMinZ = l.findVirtual(aabbi, "minZ", MethodType.methodType(int.class));
            aMaxX = l.findVirtual(aabbi, "maxX", MethodType.methodType(int.class));
            aMaxY = l.findVirtual(aabbi, "maxY", MethodType.methodType(int.class));
            aMaxZ = l.findVirtual(aabbi, "maxZ", MethodType.methodType(int.class));
            ok = true;
            DlssRuntime.LOG.info("Bons DLSS Diet: Valkyrien Skies ships get their own motion vectors");
        } catch (ClassNotFoundException e) {
            ok = false;   // Valkyrien Skies is not installed
        } catch (Throwable t) {
            ok = false;
            DlssRuntime.LOG.warn("Bons DLSS Diet: Valkyrien Skies ships stay camera-only ({})", t.toString());
        }
        return ok;
    }

    /** Calls out for every loaded ship of the level; false when ships are unavailable. */
    static boolean forEach(ClientLevel level, Consumer<Ship> out) {
        if (level == null || !init()) {
            return false;
        }
        try {
            Object w = shipWorld.invoke(level);
            if (w == null) {
                return true;
            }
            Iterable<?> ships = (Iterable<?>) loadedShips.invoke(w);
            for (Object s : ships) {
                Object box = shipAabb.invoke(s);
                Object tf = renderTransform.invoke(s);
                if (box == null || tf == null) {
                    continue;
                }
                Matrix4dc m = (Matrix4dc) shipToWorld.invoke(tf);
                out.accept(new Ship((long) shipId.invoke(s), m, (int) aMinX.invoke(box), (int) aMinY.invoke(box),
                        (int) aMinZ.invoke(box), (int) aMaxX.invoke(box) + 1.0, (int) aMaxY.invoke(box) + 1.0,
                        (int) aMaxZ.invoke(box) + 1.0));
            }
            return true;
        } catch (Throwable t) {
            ok = false;
            DlssRuntime.LOG.warn("Bons DLSS Diet: Valkyrien Skies ships stay camera-only from now on ({})", t.toString());
            return false;
        }
    }
}
