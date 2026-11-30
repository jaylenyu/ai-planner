import java.io.InputStream;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryMXBean;
import us.dateplanner.shared.region.RegionService;

/**
 * Heap retained by RegionService (regions.json -> maps), measured in isolation: used heap after a forced GC, before
 * and after loading. Run through memtest.sh region-probe (needs the exploded boot jar on the class path).
 */
public class RegionProbe {
    static long used(MemoryMXBean m) {
        for (int i = 0; i < 4; i++) {
            System.gc();
        }
        return m.getHeapMemoryUsage().getUsed();
    }

    public static void main(String[] args) throws Exception {
        MemoryMXBean m = ManagementFactory.getMemoryMXBean();
        long before = used(m);
        long t0 = System.nanoTime();
        RegionService svc;
        try (InputStream in = RegionProbe.class.getResourceAsStream("/regions/regions.json")) {
            svc = new RegionService(in);
        }
        long ms = (System.nanoTime() - t0) / 1_000_000;
        long after = used(m);
        System.out.printf("regions.json load: %d ms, retained heap = %.1f MB (before %.1f MB, after %.1f MB) [%s]%n",
                ms, (after - before) / 1048576.0, before / 1048576.0, after / 1048576.0, svc.normalize("강남"));
    }
}
