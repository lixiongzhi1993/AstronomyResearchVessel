import com.spacetraveler.planet.SurfaceOrigin;
import com.spacetraveler.surface.PlanetTextureSampler;
import com.spacetraveler.universe.PlanetLanding;
import com.spacetraveler.universe.PlanetarySystemSources;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.IntStream;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;

/** 程序行星高清外观。直接读取项目分型和体固坐标取色器，禁止二次分配 seed 或外观。 */
class BuildSurfacePack {
    static final int WIDTH = 4096;

    public static void main(String[] args) throws Exception {
        if (args.length != 3) throw new IllegalArgumentException("BuildSurfacePack.java SYSTEM_ID ORBIT_INDEX OUT");
        var system = PlanetarySystemSources.INSTANCE.systemOf(args[0], 0L);
        var planet = system.getPlanets().get(Integer.parseInt(args[1]));
        var body = PlanetLanding.INSTANCE.bodyScaleOf(planet);
        var surface = body.getSurface();
        if (surface == null || surface.getOrigin() != SurfaceOrigin.INFERRED)
            throw new IllegalArgumentException("仅烘焙程序行星，保护目录天体的专属图");
        var kind = PlanetLanding.INSTANCE.surfaceKindOf(planet);
        var sampler = ThreadLocal.withInitial(() -> new PlanetTextureSampler(body, kind, true));
        var root = Files.createDirectories(Path.of(args[2]));
        var dir = Files.createDirectory(root.resolve(Long.toString(surface.getSeed())));
        bake(sampler, dir.resolve("global.jpg"), false);
        bake(sampler, dir.resolve("cap.jpg"), true);
        double r = body.getRadiusM();
        double volume = (4.0 * Math.PI / 3.0) * r * r * r;
        var id = surface.getBodyId().replace("\\", "\\\\").replace("\"", "\\\"");
        if (id.chars().anyMatch(c -> c < 32)) throw new IllegalArgumentException("invalid body id");
        // 清单最后写入，加载器不会认领未完成的烘焙。
        Files.writeString(dir.resolve("manifest.json"), """
            {"version":2,"bodyId":"%s","style":"%s","seed":"%s","volume_m3":%s}
            """.formatted(id, surface.getStyle().name(), surface.getSeed(), Double.toString(volume)));
        System.out.println(surface.getBodyId() + " " + surface.getStyle() + " " + dir);
    }

    /** 经度零点和球冠中心均为 +Z，正东 +X，北极 +Y。球冠半宽 52 度。 */
    static void bake(ThreadLocal<PlanetTextureSampler> samplers, Path file, boolean cap) throws Exception {
        int h = cap ? WIDTH : WIDTH / 2;
        var map = new BufferedImage(WIDTH, h, BufferedImage.TYPE_INT_RGB);
        var pixels = ((DataBufferInt) map.getRaster().getDataBuffer()).getData();
        IntStream.range(0, h).parallel().forEach(row -> {
            var sampler = samplers.get();
            double north = (0.5 - (row + 0.5) / h) * (cap ? Math.toRadians(104) : Math.PI);
            double radius = Math.cos(north);
            for (int col = 0; col < WIDTH; col++) {
                double east = ((col + 0.5) / WIDTH - 0.5) * (cap ? Math.toRadians(104) : 2 * Math.PI);
                double x, y, z;
                if (cap) {
                    double theta = Math.hypot(north, east);
                    double scale = theta == 0 ? 1.0 : Math.sin(theta) / theta;
                    x = east * scale;
                    y = north * scale;
                    z = Math.cos(theta);
                } else {
                    x = radius * Math.sin(east);
                    y = Math.sin(north);
                    z = radius * Math.cos(east);
                }
                pixels[row * WIDTH + col] = sampler.rgb(x, y, z, 1.0);
            }
        });
        var writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        try (var output = ImageIO.createImageOutputStream(file.toFile())) {
            writer.setOutput(output);
            var options = writer.getDefaultWriteParam();
            options.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            options.setCompressionQuality(0.96f);
            writer.write(null, new IIOImage(map, null, null), options);
        } finally {
            writer.dispose();
        }
    }
}
