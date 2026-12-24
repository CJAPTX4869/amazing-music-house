package com.example.music.config;

import com.example.music.security.JwtInterceptor;
import lombok.RequiredArgsConstructor;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.converter.ResourceRegionHttpMessageConverter;
import org.springframework.http.MediaType;
import org.springframework.core.io.support.ResourceRegion;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.List;
import java.lang.reflect.Type;

/**
 * Web MVC 配置：注册 JWT 拦截器
 */
@Configuration
@RequiredArgsConstructor
public class WebMvcConfig implements WebMvcConfigurer {

    private final JwtInterceptor jwtInterceptor;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(jwtInterceptor)
                .addPathPatterns("/**")
                .excludePathPatterns("/error", "/favicon.ico");
    }

    /**
     * 音频流 Range 返回 ResourceRegion，需要 ResourceRegionHttpMessageConverter。
     * 部分 Boot 3.5 自动配置组合下默认转换器列表不含它，真实上传 FLAC/MP3 后
     * /songs/{id}/stream 会报 "No converter for ResourceRegion with preset Content-Type"，
     * 导致本地存储模式所有歌曲无法播放。这里显式兜底注册，避免依赖自动配置是否命中。
     */
    @Override
    public void extendMessageConverters(List<HttpMessageConverter<?>> converters) {
        // 注意：控制器方法签名是 ResponseEntity<?>，Spring 会把目标类型当作 Object，
        // 原版 converter 的 canWrite 只看 Type（不看实际 clazz）会误判 false。
        // 这里放一个同时认 clazz 的子类在最前，确保本地 Range 流返回 206+音频字节。
        converters.add(0, new WildcardResourceRegionHttpMessageConverter());
    }

    private static final class WildcardResourceRegionHttpMessageConverter
            extends ResourceRegionHttpMessageConverter {

        @Override
        public boolean canWrite(Type type, Class<?> clazz, MediaType mediaType) {
            return (clazz != null && ResourceRegion.class.isAssignableFrom(clazz))
                    || super.canWrite(type, clazz, mediaType);
        }

        @Override
        public boolean canWrite(Class<?> clazz, MediaType mediaType) {
            return (clazz != null && ResourceRegion.class.isAssignableFrom(clazz))
                    || super.canWrite(clazz, mediaType);
        }
    }
}
