package com.example.music.config;

import com.obs.services.ObsClient;
import com.obs.services.ObsConfiguration;
import com.example.music.common.exception.BusinessException;
import com.example.music.common.response.ResultCode;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.StringUtils;

/**
 * OBS 客户端。
 * <p>
 * 区域域名在同地域 ECS 上就解析成内网地址（实测 obs.cn-north-4 在本机解析为 100.125.x.x），
 * 所以不需要、也不存在单独的"内网 endpoint"：OBS 每个区域只有一个 endpoint，不区分内外网。
 * 同一个域名从公网访问则解析为公网地址，签名 URL 交给客户端用没有问题。
 */
@Configuration
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "app.obs", name = "enabled", havingValue = "true")
public class ObsClientConfig {

    private final ObsProperties obsProperties;

    @Bean(destroyMethod = "close")
    public ObsClient obsClient() {
        if (!StringUtils.hasText(obsProperties.getAk())
                || !StringUtils.hasText(obsProperties.getSk())
                || !StringUtils.hasText(obsProperties.getEndpoint())
                || !StringUtils.hasText(obsProperties.getBucket())) {
            throw new BusinessException(ResultCode.PARAM_ERROR,
                    "OBS 已启用，但 OBS_AK / OBS_SK / OBS_ENDPOINT / OBS_BUCKET 未配置完整");
        }

        ObsConfiguration configuration = new ObsConfiguration();
        configuration.setEndPoint(forceHttps(obsProperties.getEndpoint()));
        configuration.setConnectionTimeout(30000);
        configuration.setSocketTimeout(120000);
        configuration.setMaxErrorRetry(3);
        return new ObsClient(obsProperties.getAk(), obsProperties.getSk(), configuration);
    }

    /**
     * 3.26.9 的 ObsConfiguration 没有 setProtocol，协议只由 endpoint 前缀决定。
     * 不写死 https，配置漏写前缀就会退化成明文签名 URL，页面一旦上 https 会被混合内容拦截。
     */
    private String forceHttps(String endpoint) {
        String trimmed = endpoint.trim();
        if (trimmed.startsWith("https://")) {
            return trimmed;
        }
        if (trimmed.startsWith("http://")) {
            return "https://" + trimmed.substring("http://".length());
        }
        return "https://" + trimmed;
    }
}
