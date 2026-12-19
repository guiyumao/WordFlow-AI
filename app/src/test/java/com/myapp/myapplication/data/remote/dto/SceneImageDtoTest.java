package com.myapp.myapplication.data.remote.dto;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.google.gson.Gson;

import org.junit.Test;

/** Locks the wire format of the scene-image reply: the server speaks snake_case. */
public class SceneImageDtoTest {

    private static final String BODY = "{"
            + "\"key\":\"e28495ddc48191a7\","
            + "\"asset_id\":\"e28495ddc48191a7\","
            + "\"word\":\"algorithm\","
            + "\"sense\":0,"
            + "\"slot\":0,"
            + "\"provider\":\"generate\","
            + "\"provider_name\":\"pollinations\","
            + "\"license\":\"AI 生成\","
            + "\"author\":\"WordFlow\","
            + "\"source_url\":\"\","
            + "\"attribution\":\"AI 生成配图\","
            + "\"width\":800,"
            + "\"height\":600,"
            + "\"cached\":true,"
            + "\"audit_status\":\"REVIEW_REQUIRED\","
            + "\"audit_score\":0.0,"
            + "\"audit_reasons\":[\"generated:needs_human\"],"
            + "\"audit_source\":\"auto-heuristic-v1\","
            + "\"url\":\"/api/v1/ai/scene-image/file?key=e28495ddc48191a7\""
            + "}";

    @Test
    public void snake_case_fields_are_read() {
        SceneImageDtos.Meta meta = new Gson().fromJson(BODY, SceneImageDtos.Meta.class);
        assertEquals("e28495ddc48191a7", meta.key);
        assertEquals("e28495ddc48191a7", meta.assetId);
        assertEquals("pollinations", meta.providerName);
        assertEquals("REVIEW_REQUIRED", meta.auditStatus);
        assertEquals(1, meta.auditReasons.length);
        assertEquals("auto-heuristic-v1", meta.auditSource);
    }

    @Test
    public void a_review_picture_is_flagged_for_the_card() {
        // The credit line appends 语义待复核 only when this status survives parsing; before the
        // @SerializedName annotations auditStatus was null and every picture looked approved.
        SceneImageDtos.Meta meta = new Gson().fromJson(BODY, SceneImageDtos.Meta.class);
        assertTrue("REVIEW_REQUIRED".equals(meta.auditStatus));
    }
}
