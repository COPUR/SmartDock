package org.dromara.test.system;

import org.dromara.common.oss.port.ObjectRef;
import org.dromara.common.oss.port.ObjectStream;
import org.dromara.common.oss.profile.PublicOssReadRouter;
import org.dromara.system.controller.system.SysOssPublicReadController;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Verifies {@link SysOssPublicReadController} routes public {@code /oss/{logicalBucket}/**} reads
 * to the tenant's bound storage profile (SMD-51).
 */
@Tag("local")
class SysOssPublicReadControllerTest {

    @Test
    void streamsRoutedPublicObjectWithResolvedMimeAndLength() throws Exception {
        PublicOssReadRouter router = mock(PublicOssReadRouter.class);
        byte[] content = "avatar-bytes".getBytes(StandardCharsets.UTF_8);
        ObjectStream stream = new ObjectStream(
            ObjectRef.of("media", "2027/01/02/u1.png"),
            new ByteArrayInputStream(content),
            content.length,
            "image/png",
            "\"etag-avatar\""
        );
        when(router.routePublicRead("000000", "/oss/avatars/2027/01/02/u1.png"))
            .thenReturn(new PublicOssReadRouter.RoutedOssObject(
                "media",
                "avatars",
                "smartdock-avatars",
                "2027/01/02/u1.png",
                stream
            ));

        SysOssPublicReadController controller = new SysOssPublicReadController(router);
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/oss/avatars/2027/01/02/u1.png");
        MockHttpServletResponse resp = new MockHttpServletResponse();

        controller.readPublicObject("avatars", req, resp);

        assertThat(resp.getContentType()).isEqualTo("image/png");
        assertThat(resp.getContentLength()).isEqualTo(content.length);
        assertThat(resp.getContentAsByteArray()).isEqualTo(content);
    }
}
