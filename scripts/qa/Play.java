import android.media.*;
import java.nio.file.*;
public class Play { public static void main(String[] a) throws Exception {
  byte[] b = Files.readAllBytes(Paths.get(a[0])); int n=b.length-44;
  AudioTrack t = new AudioTrack(AudioManager.STREAM_MUSIC,16000,AudioFormat.CHANNEL_OUT_MONO,AudioFormat.ENCODING_PCM_16BIT,n,AudioTrack.MODE_STATIC);
  t.write(b,44,n); t.play(); Thread.sleep(n/32+300); System.out.println("played "+n/32000.0); System.exit(0);
}}
