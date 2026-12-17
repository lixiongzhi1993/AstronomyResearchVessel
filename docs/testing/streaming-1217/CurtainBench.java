import com.spacetraveler.drive.ThrottleTier;
import com.spacetraveler.warp.WarpRedshiftCurtain;
import java.lang.management.ManagementFactory;
import com.sun.management.ThreadMXBean;
import java.util.Arrays;
public class CurtainBench {
    static volatile long sum;
    static long batch(int n) {
        long hash = 1;
        var api = WarpRedshiftCurtain.INSTANCE;
        var tuning = api.tuningOf(ThrottleTier.JUMP_GROUP);
        for(int i=0;i<n;i++) {
            var g=api.buildHalfGeometry(tuning,i%600*0.01f,1f,(i&1)==0);
            hash=hash*31+g.getColors().hashCode();
            hash=hash*31+g.getPositions().hashCode();
        }
        return hash;
    }
    public static void main(String[] args) {
        ThreadMXBean b=(ThreadMXBean)ManagementFactory.getThreadMXBean();
        long id=Thread.currentThread().getId();
        int size=1500;
        long[] bytes=new long[7],ns=new long[7];
        sum=batch(3500);
        for(int i=0;i<7;i++){
            long allocated=b.getThreadAllocatedBytes(id),start=System.nanoTime();
            sum=batch(size);
            ns[i]=(System.nanoTime()-start)/size;
            bytes[i]=(b.getThreadAllocatedBytes(id)-allocated)/size;
        }
        Arrays.sort(ns);Arrays.sort(bytes);
        System.out.printf("median_ns=%d bytes_per_half=%d hash=%d%n",ns[3],bytes[3],sum);
    }
}
