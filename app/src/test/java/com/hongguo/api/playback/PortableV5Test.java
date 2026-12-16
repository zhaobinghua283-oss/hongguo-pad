package com.hongguo.api.playback;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.Test;

import static org.junit.Assert.*;

/**
 * Cross-implementation vectors for the portable v04.10.03 signer.
 *
 * <p>Expected values were produced by the reference Node port of
 * it00021hot/hongguo-desktop {@code crates/hongguo-signer/src/portable_v5.rs}
 * with fixed entropy. They pin the URL, the timestamp-tuned ticket and every
 * signature header byte-for-byte, so a refactor cannot silently drift away from
 * what the upstream accepts.
 */
public class PortableV5Test {
    private static final String BASE = "https://api5-normal-sinfonlineb.fqnovel.com/novel/player/video_model/v1/";
    private static final String BODY = "{\"video_id\":\"7717682688408177688\",\"content_type\":1,"
            + "\"biz_param\":{\"need_all_video_definition\":true,\"video_platform\":3}}";
    private static final long NOW = 1797446800123L;
    private static final String DEVICE = "7432109876543210987";
    private static final String IID = "7432109876543210123";
    private static final String CDID = "11111111-2222-4333-8444-555555555555";
    private static final long[] ENTROPY = {111111111L, 222222222L, 333333333L, 44444L, 555555555L};

    private static PortableV5.Signed sign() {
        LinkedHashMap<String, String> q = PortableV5.deviceQuery(DEVICE, IID, CDID);
        List<Map.Entry<String, String>> entries = new ArrayList<>(q.entrySet());
        return PortableV5.signWithEntropy(BASE, entries, BODY.getBytes(StandardCharsets.UTF_8), NOW, DEVICE, ENTROPY, 1L);
    }

    @Test public void urlMatchesReferenceImplementationByteForByte() {
        String expected = BASE + "?ac=wifi&channel=update_64&aid=8662&app_name=novelread"
                + "&version_code=73932&version_name=7.3.9.32&device_platform=android&os=android&ssmix=a"
                + "&device_type=25053RT47C&device_brand=Redmi&language=zh&os_api=36&os_version=16"
                + "&manifest_version_code=73932&resolution=1280%2A2772&dpi=520&update_version_code=73932"
                + "&host_abi=arm64-v8a&dragon_device_type=phone&pv_player=73932&compliance_status=0"
                + "&need_personal_recommend=1&player_so_load=1&is_android_pad_screen=0"
                + "&iid=7432109876543210123&device_id=7432109876543210987"
                + "&cdid=11111111-2222-4333-8444-555555555555"
                + "&ts=1797446800&_rticket=1797446800123";
        assertEquals(expected, sign().url);
    }

    @Test public void signatureHeadersMatchReferenceImplementation() {
        Map<String, String> h = sign().headers;
        assertEquals("1797446800", h.get("x-khronos"));
        assertEquals("ayLckA==", h.get("x-ladon"));
        assertEquals("kNwiaw==", h.get("x-argus"));
        assertEquals("4xodIQ0SUcDXP2uczrbhQcEOFEPXoeMo3x+obgXWzkNtgCsD", h.get("x-helios"));
        assertEquals("84049cad4001b927040caa69dd689e1d1f1f7f643a0b18087b9f", h.get("x-gorgon"));
        assertEquals("ldwia72XbaHZqS8or2mMR7Kx7j2O1wABFgo1S94TgVYH2CExazZI+JTsxWO63EkbEk7LNOLM8qRznTC2kx9V6CQDtiG8WQ6F/ZGZhctD6a1+Yv8E7WsmKLt+QBfhnh9W+Lz6RDT7mfTXATeUqf24d8ZcfysSET+NhrYAm75au6/VZxGTn8vNl7u5CZFkGZN0MC+I8MrlUeFsIueqkKM+C9BP97M/sVZA+YT12D7SOmpiNSc6IIlHeNLwgpTwhg4eHs3f9g/N//4PPg0=", h.get("x-medusa"));
        assertEquals("09AD67933812C505D03AFAB65E658A8F", h.get("x-ss-stub"));
        assertEquals("1797446800123", h.get("x-ss-req-ticket"));
    }

    @Test public void deviceQueryKeepsOfficialParameterOrderAndValues() {
        LinkedHashMap<String, String> q = PortableV5.deviceQuery(DEVICE, IID, CDID);
        String[] expectedOrder = {"ac", "channel", "aid", "app_name", "version_code", "version_name",
                "device_platform", "os", "ssmix", "device_type", "device_brand", "language", "os_api",
                "os_version", "manifest_version_code", "resolution", "dpi", "update_version_code",
                "host_abi", "dragon_device_type", "pv_player", "compliance_status",
                "need_personal_recommend", "player_so_load", "is_android_pad_screen", "iid",
                "device_id", "cdid"};
        assertArrayEquals(expectedOrder, q.keySet().toArray(new String[0]));
        assertEquals("73932", q.get("version_code"));
        assertEquals("7.3.9.32", q.get("version_name"));
        assertEquals("update_64", q.get("channel"));
    }

    @Test public void invalidDeviceIdIsRejected() {
        LinkedHashMap<String, String> q = PortableV5.deviceQuery(DEVICE, IID, CDID);
        List<Map.Entry<String, String>> entries = new ArrayList<>(q.entrySet());
        byte[] body = BODY.getBytes(StandardCharsets.UTF_8);
        for (String bad : new String[]{"", "123", "0abc", "0123456789012345678", "abcdefghijklmnop"}) {
            try {
                PortableV5.signWithEntropy(BASE, entries, body, NOW, bad, ENTROPY, 1L);
                fail("expected rejection for " + bad);
            } catch (IllegalArgumentException expected) { /* ok */ }
        }
    }
}
