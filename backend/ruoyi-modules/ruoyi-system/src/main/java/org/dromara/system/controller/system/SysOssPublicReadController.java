package org.dromara.system.controller.system;

import cn.dev33.satoken.annotation.SaIgnore;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.utils.StringUtils;
import org.dromara.common.core.utils.file.FileUtils;
import org.dromara.common.oss.profile.PublicOssReadRouter;
import org.dromara.common.ratelimiter.annotation.RateLimiter;
import org.dromara.common.ratelimiter.enums.LimitType;
import org.dromara.common.tenant.helper.TenantHelper;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;

/**
 * 多后端公网 /oss/{logicalBucket}/** 读路由器（SMD-51 / Storage Migration Card G）：
 * 当不同逻辑桶（attachments / avatars / backups / smartdock）绑定到不同后端时，
 * 按当前租户绑定将只读 GET 路由到对应 Profile 的 {@code ObjectStoragePort}，
 * 私有桶或不支持匿名读的 Profile 严禁匿名直读（fail-closed）。
 */
@RequiredArgsConstructor
@RestController
@RequestMapping("/oss")
public class SysOssPublicReadController {

    private final PublicOssReadRouter publicOssReadRouter;

    @SaIgnore
    @RateLimiter(time = 60, count = 300, limitType = LimitType.IP)
    @GetMapping("/{logicalBucket}/**")
    public void readPublicObject(
        @PathVariable("logicalBucket") String logicalBucket,
        HttpServletRequest request,
        HttpServletResponse response
    ) throws IOException {
        String tenantId = TenantHelper.getTenantId();
        if (StringUtils.isBlank(tenantId)) {
            tenantId = "000000";
        }
        String requestUri = request.getRequestURI();
        int idx = requestUri.indexOf("/oss/");
        String ossPath = idx >= 0 ? requestUri.substring(idx) : ("/oss/" + logicalBucket);

        try (PublicOssReadRouter.RoutedOssObject routed = publicOssReadRouter.routePublicRead(tenantId, ossPath)) {
            String contentType = routed.stream().contentType();
            if (StringUtils.isBlank(contentType)) {
                int dot = routed.objectKey().lastIndexOf('.');
                String suffix = dot >= 0 ? routed.objectKey().substring(dot) : "";
                contentType = FileUtils.getMimeType(suffix);
            }
            if (StringUtils.isBlank(contentType)) {
                contentType = MediaType.APPLICATION_OCTET_STREAM_VALUE;
            }
            response.setContentType(contentType);
            if (routed.stream().contentLength() >= 0) {
                response.setContentLengthLong(routed.stream().contentLength());
            }
            routed.stream().writeTo(response.getOutputStream());
        }
    }
}
