import com.spacetraveler.celestial.terrain.SurfaceTerrain;
import java.security.MessageDigest;
import java.nio.ByteBuffer;
import java.util.HexFormat;

class Height {
    public static void main(String[] args) throws Exception {
        MessageDigest d=MessageDigest.getInstance("SHA-256");
        ByteBuffer b=ByteBuffer.allocate(8);
        int n=0;
        for (long seed:new long[]{0,1,991,-45,Long.MAX_VALUE,Long.MIN_VALUE}) {
            SurfaceTerrain terrain=new SurfaceTerrain(seed,seed,seed);
            for(int i=0;i<1440;i++){
                double angle=2*Math.PI*i/1440,lat=.5*Math.PI*Math.cos(i*.57);
                double x=Math.cos(angle)*Math.cos(lat),y=Math.sin(lat),z=Math.sin(angle)*Math.cos(lat);
                for (double f:new double[]{0,.012,.42,1.8,2,5,10,500,5000,1e6,1e7}) {
                    b.clear();b.putDouble(terrain.heightMeters(x,y,z,f));d.update(b.array());n++;
                }
            }
        }
        System.out.println(n+" samples SHA256 "+HexFormat.of().formatHex(d.digest()));
    }
}
