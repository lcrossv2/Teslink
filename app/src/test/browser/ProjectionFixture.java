import com.teslahub.app.AvcFragmentMuxer;
import java.io.*;
import java.util.*;

/** Feed browser-encoded access units through the production muxer in both wire formats. */
class ProjectionFixture {
    public static void main(String[] args) throws Exception {
        int width = Integer.parseInt(args[0]), height = Integer.parseInt(args[1]);
        var pictures = new BufferedReader(new InputStreamReader(System.in)).lines()
                .map(Base64.getDecoder()::decode).toList();
        for (boolean canvas : new boolean[]{true, false}) {
            var muxer = new AvcFragmentMuxer(canvas);
            for (int i = 0; i <= pictures.size(); i++) {
                var segments = muxer.accept(pictures.get(i % pictures.size()), i * 33333L, width, height);
                for (var segment : segments) {
                    if (segment instanceof AvcFragmentMuxer.Segment.Init init)
                        emit(canvas, "init", init.getBytes(), init.getMime());
                    if (segment instanceof AvcFragmentMuxer.Segment.Media media)
                        emit(canvas, "video", media.getBytes(), String.valueOf(media.getKeyframeTimeUs()));
                }
                // One 48 kHz stereo packet per video frame, using the same presentation clock.
                byte[] pcm = new byte[1600 * 4];
                for (int n = 0; n < 1600; n++) {
                    short value = (short)(4000 * Math.sin((i * 1600 + n) * 2 * Math.PI * 440 / 48000));
                    for (int channel = 0; channel < 2; channel++) {
                        pcm[4 * n + 2 * channel] = (byte)value;
                        pcm[4 * n + 2 * channel + 1] = (byte)(value >> 8);
                    }
                }
                var audio = muxer.audio(i * 33333L, 1, pcm);
                if (audio != null) emit(canvas, "audio", audio.getBytes(), "");
            }
        }
    }

    static void emit(boolean canvas, String type, byte[] bytes, String detail) {
        System.out.println((canvas ? "frames" : "mp4") + "\t" + type + "\t" + detail + "\t" +
                Base64.getEncoder().encodeToString(bytes));
    }
}
