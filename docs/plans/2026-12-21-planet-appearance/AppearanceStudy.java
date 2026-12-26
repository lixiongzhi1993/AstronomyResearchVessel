// Design experiment, not an application generator. Run from repository root with the app classes.
// Only visits synthetic planets and compares labels, never loads Android graphics or touches saves.
import com.spacetraveler.math.Fnv1aHashKt;
import com.spacetraveler.planet.PlanetSurfaceKind;
import com.spacetraveler.starmap.*;
import com.spacetraveler.starmap.immersive.ImmersiveStructureSource;
import com.spacetraveler.surface.PlanetAppearanceSource;
import com.spacetraveler.universe.*;
import java.nio.file.*;
import java.util.*;

class AppearanceStudy {
    // Relative art weights by climate candidate. Entries with no weight are excluded.
    static final String[] rows = {
        "R1 30 R2 14 I1 31 I3 25",             // cold       <150 K
        "R1 14 R4 18 I1 18 I2 38 I3 12",       // cool       150..245
        "O1 43 O2 32 I2 10 C1 15",             // temperate  245..360
        "R1 10 R2 14 R3 33 R4 21 C1 22",       // warm       360..650
        "R1 12 R2 27 R4 18 R5 30 C1 13",       // hot        650..1400
        "R5 32 L1 68",                         // extreme   >=1400
        "G1 60 G2 40",                         // cool, smaller giant
        "G2 30 G3 45 G4 25",                   // warm, smaller giant
        "G1 12 G2 13 G3 43 G4 32",             // cool, larger giant
        "G3 26 G4 74"                          // warm, larger giant
    };
    record Option(String style, int weight) {}
    static List<Option> parse(String row) {
        String[] parts = row.split(" ");
        var options = new ArrayList<Option>();
        for (int i=0; i<parts.length; i+=2) options.add(new Option(parts[i],Integer.parseInt(parts[i+1])));
        return options;
    }
    static final List<List<Option>> table = Arrays.stream(rows).map(AppearanceStudy::parse).toList();

    // Stress alternative: spread the cold population across landforms that survive a coarse read.
    static final List<List<Option>> robust = List.of(
        parse("R1 18 R2 8 I1 18 I3 17 R4 16 I2 19 R5 4"),
        parse("R1 10 R4 22 I1 16 I2 34 I3 10 R5 8"),
        table.get(2),
        parse("R1 7 R2 9 R3 35 R4 20 R5 8 C1 21"),
        parse("R1 7 R2 16 R4 18 R5 44 C1 15"),
        table.get(5),table.get(6),table.get(7),table.get(8),table.get(9)
    );

    static int row(PlanetSurfaceKind kind, double t) {
        if (kind == PlanetSurfaceKind.ICE_GIANT) return t<360 ? 6 : 7;
        if (kind == PlanetSurfaceKind.GAS_GIANT) return t<360 ? 8 : 9;
        return t<150 ? 0 : t<245 ? 1 : t<360 ? 2 : t<650 ? 3 : t<1400 ? 4 : 5;
    }

    static String pick(int r, double gravity, double u, String prior, double penalty) {
        return pick(r,gravity,u,prior,penalty,false);
    }
    static String pick(int r, double gravity, double u, String prior, double penalty, boolean coarse) {
        var options = (coarse ? robust : table).get(r);
        // A gravity bias for thick clouds, not an atmospheric escape model.
        double sum = 0;
        for (var o:options) sum += weight(o,gravity,prior,penalty,coarse);
        double target = u*sum;
        for (var o:options) {
            if ((target -= weight(o,gravity,prior,penalty,coarse))<0) return o.style;
        }
        throw new IllegalStateException("Empty selection: "+r);
    }
    static double weight(Option o,double gravity,String prior,double penalty,boolean coarse) {
        double w = o.weight * ((coarse ? merge(o.style) : o.style).equals(prior) ? penalty : 1);
        return o.style.equals("C1") ? w*Math.clamp(gravity,0.25,1.25) : w;
    }

    // Deliberately merge potentially confusable shapes. This is a sensitivity test, not image analysis.
    static String merge(String s) {
        return switch (s) {
            case "I1","I3" -> "ice";
            case "R1","R2" -> "craters";
            case "G1","G2" -> "blue";
            case "G3","G4" -> "bands";
            case "O1","O2" -> "sea";
            default -> s;
        };
    }

    static final class Stat {
        final SortedMap<String,Integer> counts = new TreeMap<>();
        int n, pairs, duplicates, triples, runs;
        String prev, before;
        void add(String label, boolean first) {
            if (first) { prev=null; before=null; }
            counts.merge(label,1,Integer::sum);
            n++;
            if (prev!=null) {
                pairs++;
                if (label.equals(prev)) duplicates++;
            }
            if (before!=null) {
                triples++;
                if (label.equals(prev) && label.equals(before)) runs++;
            }
            before=prev;
            prev=label;
        }
        void show(String name) {
            int peak=Collections.max(counts.values());
            double sumSquares=counts.values().stream().mapToDouble(v->(double)v*v).sum();
            System.out.printf("%-12s top=%s %.2f%% effective=%.2f pair=%d/%d %.2f%% triple=%d/%d %.2f%%%n",
                name,counts.entrySet().stream().filter(e->e.getValue()==peak).findFirst().get(),
                100.*peak/n,(double)n*n/sumSquares,duplicates,pairs,100.*duplicates/pairs,runs,triples,100.*runs/triples);
        }
    }

    static final class Study {
        final Stat base=new Stat(),split=new Stat(),climate=new Stat(),independent=new Stat(),
            soft=new Stat(),hard=new Stat(),merged=new Stat(),fineB=new Stat(),groupB=new Stat(),rawB=new Stat(),firstOrbit=new Stat();
        final TreeMap<String,String> examples=new TreeMap<>();
        final Set<Long> oldSeeds=new HashSet<>();
        int systems, cold, hot, changed;
        void visit(String id) {
            var system=PlanetarySystemSources.INSTANCE.systemOf(id,0L);
            if (!system.getVirtual()) throw new IllegalStateException("Authored system "+id);
            systems++;
            int i=0;
            for (var p:system.getPlanets()) {
                boolean first=i==0;
                var body=PlanetLanding.INSTANCE.bodyScaleOf(p);
                oldSeeds.add(body.getSeed());
                var kind=PlanetLanding.INSTANCE.surfaceKindOf(p);
                var old=PlanetAppearanceSource.INSTANCE.appearanceOf(kind,body).getPreset().name();
                double t=p.getEquilibriumTemperatureK();
                int r=row(kind,t);
                base.add(old,first);
                if (old.equals("MARTIAN")) { if (t<245) cold++; else hot++; }
                split.add(old.equals("MARTIAN") ? (t<245 ? "cold" : "hot") : old, first);
                climate.add("T"+r,first);
                long seed=Fnv1aHashKt.fnv1a64("appearance/v2/"+id+"/planet/"+i+"/structure");
                double u=new SplitMix64(seed).nextDouble();
                double g=p.getSurfaceGravityG();
                String raw=pick(r,g,u,null,1);
                String result=pick(r,g,u,first ? null : soft.prev,.5);
                independent.add(raw,first);
                soft.add(result,first);
                hard.add(pick(r,g,u,first ? null : hard.prev,0),first);
                merged.add(merge(result),first);
                String b=pick(r,g,u,first ? null : groupB.prev,.5,true);
                if (!examples.containsKey(b))
                    examples.put(b,String.format("%s/%d %.1fK",id,i,t));
                fineB.add(b,first);
                groupB.add(merge(b),first);
                rawB.add(merge(pick(r,g,u,null,1,true)),first);
                if (first) firstOrbit.add(merge(b),true);
                if (!result.equals(raw)) changed++;
                i++;
            }
        }
        void report(String title) {
            System.out.printf("%n%s systems=%d planets=%d legacySeeds=%d cold=%d hot=%d changed=%d%n",
                title, systems, base.n, oldSeeds.size(), cold, hot, changed);
            base.show("baseline"); split.show("split"); climate.show("row");
            independent.show("independent"); soft.show("half"); hard.show("no-duplicate"); merged.show("merged");
            rawB.show("B-groupRaw"); fineB.show("B-fine"); groupB.show("B-group");
            System.out.println("B-fine "+fineB.counts+"\nB-group "+groupB.counts);
            System.out.println("baseline "+base.counts+"\nrow "+climate.counts+
                "\nindependent "+independent.counts+"\nhalf "+soft.counts+
                "\nmerged "+merged.counts+"\nfirst orbit "+firstOrbit.counts);
        }
    }

    public static void main(String[] args) throws Exception {
        Locale.setDefault(Locale.ROOT);
        var catalog=ChartCatalog.Companion.parse(
            Files.readString(Path.of("app/src/main/assets/starmap/cosmicflows4-groups.tsv")),
            SkyPositions.Companion.getEMPTY());
        var targets=ChartUniverse.INSTANCE.expand(catalog,ChartUniverse.CLUSTER_BUDGET,true);
        var ids=new HashSet<String>();
        var main=new Study();
        var expanded=new Study();
        var other=new Study();
        for (var t:targets)
            if (t.getKind()==WarpTargetKind.PLANETARY_SYSTEM && ids.add(t.getId())) main.visit(t.getId());
        main.report("warp");
        System.out.println("Examples "+main.examples);
        for (var group:ChartUniverse.INSTANCE.sampleGroups(catalog,ImmersiveStructureSource.MAX_CLUSTERS)) {
            String root=StarMapTargets.INSTANCE.clusterIdOf(group.getPgc());
            for (int g=0;g<ImmersiveStructureSource.MAX_GALAXIES;g++)
                for (int s=0;s<ImmersiveStructureSource.MAX_SYSTEMS;s++) {
                    String id=root+"/g"+g+"/s"+s;
                    expanded.visit(id);
                    if (!ids.contains(id)) other.visit(id);
                }
        }
        expanded.report("expanded");
        other.report("expanded minus warp");
        // Extra check on groups not in the warp table. No group overlap with either preceding list.
        var seen=new HashSet<Integer>();
        for (var g:ChartUniverse.INSTANCE.sampleGroups(catalog,ChartUniverse.CLUSTER_BUDGET)) seen.add(g.getPgc());
        for (var g:ChartUniverse.INSTANCE.sampleGroups(catalog,ImmersiveStructureSource.MAX_CLUSTERS)) seen.add(g.getPgc());
        var fresh=new Study();
        for (var g:catalog.getGroups()) if (seen.add(g.getPgc())) {
            for (int j=0; j<ChartUniverse.SYSTEMS_PER_GROUP; j++)
                fresh.visit(StarMapTargets.INSTANCE.systemIdOf(g.getPgc(),j));
        }
        fresh.report("other groups");
    }
}
