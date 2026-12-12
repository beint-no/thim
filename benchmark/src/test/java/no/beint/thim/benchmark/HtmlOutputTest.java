package no.beint.thim.benchmark;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import no.beint.thim.HtmlOutput;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

class HtmlOutputTest {
    @Test
    void writesBenchmarkInputsAcrossBufferBoundaries() throws IOException {
        var ascii = "The catalog has 50 items and a stable heading.\n".repeat(40);
        var escape = "A & B <tag> 'quote' \"value\" and more & more.\n".repeat(20);
        var escaped = "A &amp; B &lt;tag&gt; &#39;quote&#39; &quot;value&quot; and more &amp; more.\n".repeat(20);
        var unicode = "Blåbærsyltetøy på skjerf — café résumé 日本語.\n".repeat(20);
        var raw = "<section class=\"static\">plain utf-8 bytes</section>\n".repeat(80);
        var bytes = raw.getBytes(StandardCharsets.UTF_8);
        for (var size : new int[] {7, 4096, 16384}) {
            var sink = new RecycledOutputStream();
            var output = new HtmlOutput(sink, size);
            var expected = new StringBuilder().append(ascii).append(escaped).append(unicode);
            output.text(ascii);
            output.text(escape);
            output.text(unicode);
            for (var value = 0; value < 64; value++) {
                output.text(1_000_000_000L + value);
                expected.append(1_000_000_000L + value);
            }
            output.raw(bytes, 0, bytes.length);
            output.flush();
            assertArrayEquals(expected.append(raw).toString().getBytes(StandardCharsets.UTF_8), sink.toByteArray());
        }
    }
}
