package com.example.music;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.Banner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.SpringBootVersion;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.core.env.Environment;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.io.File;
import java.io.PrintStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 音乐文件管理系统 - 后端启动类
 *
 * @author music-server
 */
@SpringBootApplication
@MapperScan("com.example.music.mapper")
// @EnableAsync 已移至 AsyncConfig（含线程池配置）
@EnableScheduling   // 孤儿文件清理、磁盘监控定时任务
public class MusicApplication {

    /** 官方 Spring Boot Banner 原文，自定义 Banner 需要先原样打印它，再追加彩蛋 */
    private static final String[] SPRING_BOOT_BANNER = {
            "  .   ____          _            __ _ _",
            " /\\\\ / ___'_ __ _ _(_)_ __  __ _ \\ \\ \\ \\",
            "( ( )\\___ | '_ | '_| | '_ \\/ _` | \\ \\ \\ \\",
            " \\\\/  ___)| |_)| | | | | || (_| |  ) ) ) )",
            "  '  |____| .__|_| |_|_| |_\\__, | / / / /",
            " =========|_|==============|___/=/_/_/_/"
    };

    /** 故障彩蛋在启动时由 OpsBanner 缓存，避免异常处理器反向依赖 Spring 容器 */
    private static volatile List<String> FAILURE_ARTS = List.of();

    /** 同一故障可能在几秒内触发多次 500，冷却期内只打印一次，防止彩蛋刷屏污染控制台 */
    private static final AtomicLong LAST_FAILURE_ART_AT = new AtomicLong(0L);
    private static final long FAILURE_ART_COOLDOWN_MS = 60_000L;

    public static void main(String[] args) {
        SpringApplication application = new SpringApplication(MusicApplication.class);
        application.setBanner(new OpsBanner());
        application.run(args);
    }

    /**
     * 出现 500 级系统异常时随机打印一张彩蛋。
     * 走 System.err 而不是 logger：控制台看得见，按天轮转的文件日志里保持纯结构化、不被 ASCII 图撑大。
     */
    public static void printFailureArt() {
        long now = System.currentTimeMillis();
        long last = LAST_FAILURE_ART_AT.get();
        if (now - last < FAILURE_ART_COOLDOWN_MS || !LAST_FAILURE_ART_AT.compareAndSet(last, now)) {
            return;
        }
        List<String> arts = FAILURE_ARTS;
        if (!arts.isEmpty()) {
            System.err.println(arts.get(ThreadLocalRandom.current().nextInt(arts.size())));
        }
    }

    /** 读取 application.yml 里连续编号的彩蛋；运维增删文案不需要改代码 */
    private static List<String> arts(Environment environment, String prefix) {
        List<String> result = new ArrayList<>();
        for (int i = 1; i <= 16; i++) {
            String value = environment.getProperty(prefix + i);
            if (value == null || value.isBlank()) {
                break;
            }
            result.add(value);
        }
        return result;
    }

    private static String pick(List<String> list) {
        return list.isEmpty() ? "" : list.get(ThreadLocalRandom.current().nextInt(list.size()));
    }

    /**
     * 启动 Banner：官方 Banner -> 运维摘要（日志位置/轮转策略） -> 随机彩蛋。
     * 全部用 out 直接输出，不经过日志框架，因此不会带时间戳前缀、也不会写进文件日志。
     */
    private static final class OpsBanner implements Banner {

        @Override
        public void printBanner(Environment environment, Class<?> sourceClass, PrintStream out) {
            FAILURE_ARTS = arts(environment, "app.art.failure-");

            for (String line : SPRING_BOOT_BANNER) {
                out.println(line);
            }
            String version = SpringBootVersion.getVersion();
            out.println(" :: Spring Boot ::               " + (version == null ? "" : "(v" + version + ")"));
            out.println();

            String logName = environment.getProperty("logging.file.name", "./logs/music-server.log");
            String profiles = String.join(",", environment.getActiveProfiles());
            out.println("------------------------------------------------------------------------");
            out.println("  music-server | profile: " + (profiles.isEmpty() ? "default" : profiles)
                    + " | port: " + environment.getProperty("server.port", "8080")
                    + " | Java: " + System.getProperty("java.version"));
            out.println("  当前日志: " + new File(logName).getAbsolutePath());
            out.println("  轮转策略: 每天一次 / 单文件 "
                    + environment.getProperty("logging.logback.rollingpolicy.max-file-size", "200MB")
                    + " / 保留 " + environment.getProperty("logging.logback.rollingpolicy.max-history", "30")
                    + " 天 / UTF-8 / 服务未启动不产生文件");
            out.println("------------------------------------------------------------------------");
            out.println();

            String art = pick(arts(environment, "app.art.startup-"));
            if (!art.isEmpty()) {
                out.println(art);
                out.println();
            }
        }
    }
}
