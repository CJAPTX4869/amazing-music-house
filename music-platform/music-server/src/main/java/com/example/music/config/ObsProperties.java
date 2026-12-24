package com.example.music.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Data
@Component
@ConfigurationProperties(prefix = "app.obs")
public class ObsProperties {

    private boolean enabled = false;

    private String ak = "";

    private String sk = "";

    private String endpoint = "obs.cn-north-4.myhuaweicloud.com";

    private String bucket = "music-data-obs";

    private long signedUrlExpirationSeconds = 3600L;
}
