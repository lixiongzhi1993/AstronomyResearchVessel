import com.spacetraveler.surface.SkinPixelStore;
import com.spacetraveler.universe.*;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.Arrays;
import kotlin.Unit;

/** Standalone JVM check. No app storage or SDK handles. Uses the compiled Debug classes. */
public final class SkyRoundTrip {
    private static final int W = 2048, H = 1024;
    private static final ArrayDeque<Runnable> writes = new ArrayDeque<>();

    private static SkinPixelStore open(File dir, String system) {
        var store = new SkinPixelStore(dir, 16L << 20, writes::addLast,
                dir::getUsableSpace, System::currentTimeMillis, 128L << 20);
        store.open(system);
        return store;
    }

    private static int[] missing() {
        throw new AssertionError("unexpected regeneration");
    }

    public static void main(String[] args) throws Exception {
        File dir = Files.createTempDirectory("sky-roundtrip-").toFile();
        try {
            var buffers = new SkyBakeBuffers();
            var orders = new GalaxySkyBakeOrder[] {
                GalaxySkyBakeOrder.Companion.following("chart:group/1014/g0", 7.56, -.19, 271.75),
                GalaxySkyBakeOrder.Companion.following("chart:group/1014/g0", 7.56, -.19, 281.75),
                GalaxySkyBakeOrder.Companion.entry("chart:group/5064336/g0"),
                GalaxySkyBakeOrder.Companion.entry(HomeGalaxy.ID)
            };
            System.out.print("order,payload_bytes,final_bytes,compared,different,ram_pending,after_trim,reopened\n");
            for (var order : orders) {
                String id = order.getGalaxyId(), key = "test-sky-v1:" + order.getKey();
                int[] full = GalaxySkyTextureKt.renderGalaxySkyPixels(
                        InteriorSkyRadianceSource.Companion.of(id, order.getParameters()),
                        W, H, 128, 64, SkyNebula.INSTANCE.seedOf(id), 0, null,
                        seed -> SkyNebulaOverlay.INSTANCE.gridOf(seed, SkyNebulaBand.Companion.getGALACTIC()),
                        log -> Unit.INSTANCE, buffers).clone();
                // Detach from reusable scratch before handing immutable data to a deferred writer.
                int[] snapshot = buffers.getDetail().clone();
                int n = snapshot.length;
                var store = open(dir, id);
                var first = store.obtain(key, id, n, () -> true, () -> true, () -> snapshot);
                Arrays.fill(buffers.getDetail(), 0x55aa55aa);
                Arrays.fill(buffers.getPixels(), 0x55aa55aa);
                var pending = store.obtain(key, id, n, () -> true, () -> true, SkyRoundTrip::missing);
                if (first.getPixels() != snapshot || pending.getPixels() != snapshot ||
                        !pending.getSource().equals("ram") || writes.size() != 1 ||
                        store.inMemory$app_debug(key) != null) throw new AssertionError("bad pending state");
                writes.removeFirst().run();
                if (!Boolean.TRUE.equals(store.inMemory$app_debug(key))) throw new AssertionError("missing backup");
                store.trim();
                var disk = store.obtain(key, id, n, () -> true, () -> true, SkyRoundTrip::missing);
                var reopened = open(dir, id).obtain(key, id, n, () -> true, () -> true, SkyRoundTrip::missing);
                if (!disk.getSource().equals("disk") || !reopened.getSource().equals("disk")
                        || !Arrays.equals(snapshot, disk.getPixels())
                        || !Arrays.equals(snapshot, reopened.getPixels())) throw new AssertionError("bad disk state");
                int[] restored = GalaxySkyTextureKt.upscaleDouble(reopened.getPixels(), W / 2, H / 2, null);
                if (restored.length != W * H || full.length != restored.length) throw new AssertionError("size");
                int different = 0;
                for (int i = 0; i < full.length; ++i) if (restored[i] != full[i]) different++;
                System.out.printf("%s,%d,%d,%d,%d,%s,%s,%s\n", order.getKey(), n * 4, full.length * 4,
                        full.length, different, pending.getSource(), disk.getSource(), reopened.getSource());
                if (different != 0) throw new AssertionError("pixel mismatch");
            }
        } finally {
            try (var files = Files.list(dir.toPath())) {
                for (var path : files.toList()) Files.delete(path);
            }
            Files.delete(dir.toPath());
        }
    }
}
