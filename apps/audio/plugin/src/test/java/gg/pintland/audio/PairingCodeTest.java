package gg.pintland.audio;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class PairingCodeTest {

    @Test
    void roundTrips() {
        String token = TokenStore.mint();
        PairingCode.Parsed p = PairingCode.decode(
            PairingCode.encode("ws://203.0.113.10:8064/ctl", token));
        assertNotNull(p);
        assertEquals("ws://203.0.113.10:8064/ctl", p.wsUrl());
        assertEquals(token, p.token());
    }

    @Test
    @DisplayName("carries a full URL, so TLS is a config change and not a format change")
    void supportsWssAndAPath() {
        PairingCode.Parsed p = PairingCode.decode(
            PairingCode.encode("wss://audio.pintland.gg/ctl", "tok"));
        assertNotNull(p);
        assertEquals("wss://audio.pintland.gg/ctl", p.wsUrl());
    }

    @Test
    @DisplayName("IPv6 literals contain colons, which is why host:port was rejected")
    void survivesIpv6Literals() {
        String url = "ws://[2001:db8::1]:8064/ctl";
        PairingCode.Parsed p = PairingCode.decode(PairingCode.encode(url, "tok"));
        assertNotNull(p);
        assertEquals(url, p.wsUrl());
    }

    @Test
    @DisplayName("a truncated copy is caught immediately instead of timing out later")
    void rejectsTruncatedCodes() {
        String code = PairingCode.encode("ws://host:8064/ctl", TokenStore.mint());
        for (int cut = 1; cut < 12; cut++) {
            assertNull(PairingCode.decode(code.substring(0, code.length() - cut)),
                "must reject a code missing " + cut + " characters");
        }
    }

    @Test
    void rejectsATamperedChecksum() {
        String code = PairingCode.encode("ws://host:8064/ctl", "tok");
        String tampered = code.substring(0, code.length() - 1)
            + (code.endsWith("a") ? "b" : "a");
        assertNull(PairingCode.decode(tampered));
    }

    @Test
    void rejectsMalformedInput() {
        assertNull(PairingCode.decode(null));
        assertNull(PairingCode.decode(""));
        assertNull(PairingCode.decode("hello"));
        assertNull(PairingCode.decode("pintland1:"));
        assertNull(PairingCode.decode("pintland1:onlyonepart"));
        assertNull(PairingCode.decode("pintland://pair?token=abc"));  // the v1.0 format
    }

    @Test
    @DisplayName("only ws/wss survive decoding, so a code cannot point at anything else")
    void rejectsNonWebsocketSchemes() {
        String bad = PairingCode.encode("http://host:8064/ctl", "tok");
        assertNull(PairingCode.decode(bad));
    }

    @Test
    void toleratesSurroundingWhitespaceFromACopyPaste() {
        String code = PairingCode.encode("ws://host:8064/ctl", "tok");
        assertNotNull(PairingCode.decode("  " + code + "\n"));
    }

    @Test
    @DisplayName("the prefix makes a clipboard matcher's false-positive rate ~zero")
    void hasADistinctivePrefix() {
        assertTrue(PairingCode.encode("ws://h/ctl", "t").startsWith("pintland1:"));
    }

    /**
     * Pins the wire format against the JavaScript decoder in
     * desktop/src/pairing-code.js. The plugin writes these codes and the app
     * reads them, so a change to either side that the other does not follow
     * would break pairing for every player at once -- and would only show up on
     * a real machine. The same literal is asserted in desktop/test/pairing.test.mjs.
     */
    @Test
    @DisplayName("byte-identical to the JavaScript implementation")
    void matchesTheJavascriptImplementation() {
        assertEquals(
            "pintland1:ws%3A%2F%2F203.0.113.10%3A8064%2Fctl:testtoken123:db6f63",
            PairingCode.encode("ws://203.0.113.10:8064/ctl", "testtoken123"));
    }
}
