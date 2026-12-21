import com.spacetraveler.musicbox.adapter.EarthRecord;
import com.spacetraveler.musicbox.adapter.RecordInput;
import com.spacetraveler.musicbox.body.*;
import com.spacetraveler.musicbox.record.*;

import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.file.*;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.util.*;
import javax.imageio.ImageIO;

import static java.nio.charset.StandardCharsets.UTF_8;

/** Build-time only. Reuse the app's Earth, cover projection, container layout and import checks. */
class BuildEarthRecord {
    private record Track(Path file, String sha256) {}

    public static void main(String[] args) throws Exception {
        Path root = Path.of(args[0]);
        Path assets = root.resolve("app/src/main/assets");
        Path output = Path.of(args[1]).resolve(EarthRecord.ASSET);
        BodyDescriptor earth = EarthRecord.INSTANCE.descriptor();
        int width = BodyRelief.FULL_WIDTH;
        BufferedImage global = ImageIO.read(assets.resolve("planet-v1/" + earth.getAppearance().getSeed() + "-global.jpg").toFile());
        BufferedImage albedo = new BufferedImage(width, width / 2, BufferedImage.TYPE_INT_RGB);
        var graphics = albedo.createGraphics();
        graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        graphics.drawImage(global, 0, 0, width, width / 2, null);
        graphics.dispose();

        // Elevation is a linear byte, not an sRGB channel. Clamp the sea floor before averaging.
        var dem = ImageIO.read(assets.resolve("earth/height_2048.png").toFile()).getRaster();
        int stride = dem.getWidth();
        byte[] height = BodyRelief.INSTANCE.reduce(stride,
            index -> Math.max(140, dem.getSample(index % stride, index / stride, 0)));
        var surface = new RecordSurface(encode(albedo, "png"), height, width, null);
        int size = BodyBake.DEFAULT_ICON_SIZE;
        int[] pixels = BodyBake.INSTANCE.bakeIcon(earth.getAppearance(), size, BodyBake.INSTANCE.getDEFAULT_ICON_SUN(),
            albedo.getRGB(0, 0, width, width / 2, null, 0, width), width, false);
        var icon = new BufferedImage(size, size, BufferedImage.TYPE_INT_RGB);
        icon.setRGB(0, 0, size, size, pixels, 0, size);
        byte[] cover = encode(icon, "jpeg");
        var archived = surface.archive(earth, cover);
        var payloads = Map.of(
            RecordLayout.ALBEDO_ENTRY, surface.getAlbedo(),
            RecordLayout.HEIGHT_ENTRY, height,
            RecordLayout.BODY_ENTRY, BodyDescriptorCodec.INSTANCE.encode(archived).getBytes(UTF_8),
            RecordLayout.PLAYBACK_ENTRY, RecordPlaybackStateCodec.INSTANCE.encode(new RecordPlaybackState()).getBytes(UTF_8),
            "credits.md", Files.readAllBytes(assets.resolve("musicbox/SOURCE.md")));
        var specs = new ArrayList<RecordLayout.EntrySpec>();
        payloads.forEach((name, data) -> specs.add(new RecordLayout.EntrySpec(name, data.length, null, null)));
        var tracks = new LinkedHashMap<String, Track>();
        for (String row : Files.readAllLines(root.resolve("tools/musicbox/earth-tracks.tsv"))) {
            if (row.startsWith("#") || row.isBlank()) continue;
            String[] columns = row.split("\t");
            Path file = root.resolve("docs/musics").resolve(columns[0]);
            String title = file.getFileName().toString().replaceFirst("[.]mp3$", "");
            String name = RecordLimits.INSTANCE.trackEntryName(tracks.size() + 1, "mp3");
            tracks.put(name, new Track(file, columns[2]));
            specs.add(new RecordLayout.EntrySpec(name, Files.size(file), title, Long.parseLong(columns[1])));
        }
        if (tracks.size() != 10) throw new IOException("Expected ten Earth tracks");

        Files.createDirectories(output.getParent());
        try (var out = new DigestOutputStream(new BufferedOutputStream(Files.newOutputStream(output)),
                                              MessageDigest.getInstance("SHA-256"))) {
            out.write(cover);
            for (var entry : layout(earth, specs, cover.length, "").getEntries()) {
                if (!entry.isTrack()) {
                    out.write(payloads.get(entry.getName()));
                    continue;
                }
                Track track = tracks.get(entry.getName());
                var digest = new DigestOutputStream(out, MessageDigest.getInstance("SHA-256"));
                Files.copy(track.file(), digest);
                if (!HexFormat.of().formatHex(digest.getMessageDigest().digest()).equals(track.sha256())) {
                    throw new IOException("Source recording changed: " + track.file());
                }
            }
            String hash = HexFormat.of().formatHex(out.getMessageDigest().digest());
            var plan = layout(earth, specs, cover.length, hash);
            out.write(Arrays.copyOf(plan.getManifestBytes(), RecordContainer.MANIFEST_CAPACITY));
            out.write(plan.getFooterBytes());
        }
        var result = RecordImportGuard.INSTANCE.inspect(new RecordInput(output.toFile()), true);
        if (!(result instanceof RecordImportGuard.Result.Accepted)) throw new IOException(result.toString());
        System.out.println("Earth record verified: " + output + " (" + Files.size(output) + " bytes)");
    }

    /** Ask the same planner for write order and final offsets. No second implementation of the format. */
    private static RecordLayout.Result.Ok layout(BodyDescriptor earth, List<RecordLayout.EntrySpec> specs,
                                                 int coverSize, String hash) {
        var identity = earth.getIdentity();
        long created = identity.getCollectedAtMs();
        var author = new RecordLineageEntry(RecordLineageEntry.ACTION_CREATE,
            "ca2ef566-be77-45b6-a18e-45ac642fc622", "SpaceTraveler", created, identity.getDisplayName());
        var plan = RecordLayout.INSTANCE.plan(new RecordWriteSpec(EarthRecord.ID, EarthRecord.ID,
            identity.getDisplayName(), identity.getFingerprint(), hash, coverSize, specs,
            RecordPlaybackMode.Companion.getDEFAULT(), created, List.of(author)));
        if (plan instanceof RecordLayout.Result.Ok ok) return ok;
        throw new IllegalArgumentException(plan.toString());
    }

    private static byte[] encode(BufferedImage image, String format) throws IOException {
        var bytes = new ByteArrayOutputStream();
        if (!ImageIO.write(image, format, bytes)) throw new IOException("No encoder for " + format);
        return bytes.toByteArray();
    }
}
