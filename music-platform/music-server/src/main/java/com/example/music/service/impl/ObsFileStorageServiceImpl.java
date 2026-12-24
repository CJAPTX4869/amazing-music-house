package com.example.music.service.impl;

import cn.hutool.core.util.HexUtil;
import cn.hutool.core.util.IdUtil;
import com.example.music.common.exception.BusinessException;
import com.example.music.common.response.ResultCode;
import com.example.music.config.ObsProperties;
import com.example.music.config.StorageProperties;
import com.example.music.constant.StorageConstants;
import com.example.music.service.FileStorageService;
import com.obs.services.ObsClient;
import com.obs.services.exception.ObsException;
import com.obs.services.model.HttpMethodEnum;
import com.obs.services.model.ObjectMetadata;
import com.obs.services.model.ObsObject;
import com.obs.services.model.PutObjectResult;
import com.obs.services.model.TemporarySignatureRequest;
import com.obs.services.model.TemporarySignatureResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.AbstractResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@Slf4j
@Service
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "app.obs", name = "enabled", havingValue = "true")
public class ObsFileStorageServiceImpl implements FileStorageService {

    private static final DateTimeFormatter DATE_DIR_FORMATTER = DateTimeFormatter.ofPattern("yyyy/MM/dd");
    private static final String DOT = ".";
    private static final String OCTET_STREAM = "application/octet-stream";

    private static final long MAX_LYRIC_SIZE = 1024 * 1024;
    private static final long MAX_COVER_SIZE = 5L * 1024 * 1024;
    private static final long MAX_AVATAR_SIZE = 2L * 1024 * 1024;
    private static final long MAX_COMMENT_IMAGE_SIZE = 5L * 1024 * 1024;
    private static final long MAX_EMOJI_SIZE = 1024 * 1024;

    private static final Set<String> ALLOWED_LYRIC_EXTENSIONS =
            new HashSet<>(Arrays.asList("lrc", "txt"));
    private static final Set<String> ALLOWED_IMAGE_EXTENSIONS =
            new HashSet<>(Arrays.asList("jpg", "jpeg", "png", "webp", "gif"));

    private final ObsClient obsClient;
    private final ObsProperties obsProperties;
    private final StorageProperties storageProperties;

    @Override
    public void validate(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException(ResultCode.FILE_EMPTY);
        }
        if (file.getSize() > storageProperties.getMaxFileSize()) {
            throw new BusinessException(ResultCode.FILE_TOO_LARGE,
                    "文件大小超过限制（最大 " + (storageProperties.getMaxFileSize() / 1024 / 1024) + "MB）");
        }

        String ext = extractExtension(file.getOriginalFilename());
        if (ext.isEmpty() || !storageProperties.getAllowedExtensions().contains(ext)) {
            throw new BusinessException(ResultCode.UNSUPPORTED_TYPE,
                    "不支持的音频格式" + (ext.isEmpty() ? "" : "：" + ext)
                            + "，仅支持 " + String.join(" / ", storageProperties.getAllowedExtensions()));
        }

        String contentType = file.getContentType();
        if (contentType != null && !contentType.trim().isEmpty()
                && !OCTET_STREAM.equalsIgnoreCase(contentType)
                && !storageProperties.getAllowedMimeTypes().contains(contentType.toLowerCase(Locale.ROOT))) {
            throw new BusinessException(ResultCode.UNSUPPORTED_TYPE, "文件类型不匹配：" + contentType);
        }

        if (!looksLikeAudio(file)) {
            throw new BusinessException(ResultCode.UNSUPPORTED_TYPE,
                    "文件内容不是有效的音频（已按文件头校验，改扩展名无效）");
        }
    }

    @Override
    public StoredFile store(MultipartFile file, String subDir) {
        validate(file);
        return upload(file, subDir, extractExtension(file.getOriginalFilename()));
    }

    @Override
    public StoredFile storeLyric(MultipartFile file) {
        validateSmallFile(file, MAX_LYRIC_SIZE, "歌词");
        String ext = extractExtension(file.getOriginalFilename());
        if (!ALLOWED_LYRIC_EXTENSIONS.contains(ext)) {
            throw new BusinessException(ResultCode.UNSUPPORTED_TYPE, "歌词文件仅支持 .lrc / .txt 格式");
        }
        return upload(file, StorageConstants.LYRIC_DIR, ext);
    }

    @Override
    public StoredFile storeCover(MultipartFile file) {
        validateImage(file, MAX_COVER_SIZE, "封面");
        return upload(file, StorageConstants.COVER_DIR, extractExtension(file.getOriginalFilename()));
    }

    @Override
    public StoredFile storeAvatar(MultipartFile file) {
        validateImage(file, MAX_AVATAR_SIZE, "头像");
        return upload(file, StorageConstants.AVATAR_DIR, extractExtension(file.getOriginalFilename()));
    }

    @Override
    public StoredFile storeCommentImage(MultipartFile file) {
        validateImage(file, MAX_COMMENT_IMAGE_SIZE, "评论配图");
        return upload(file, StorageConstants.COMMENT_DIR, extractExtension(file.getOriginalFilename()));
    }

    @Override
    public StoredFile storeEmoji(MultipartFile file) {
        validateImage(file, MAX_EMOJI_SIZE, "表情");
        return upload(file, StorageConstants.EMOJI_DIR, extractExtension(file.getOriginalFilename()));
    }

    @Override
    public Resource loadAsResource(String relativePath) {
        return new ObsResource(normalizeKey(relativePath));
    }

    @Override
    public void delete(String relativePath) {
        if (!StringUtils.hasText(relativePath)) {
            return;
        }
        try {
            obsClient.deleteObject(obsProperties.getBucket(), normalizeKey(relativePath));
        } catch (Exception e) {
            log.warn("删除 OBS 对象失败（已忽略）：{} - {}", relativePath, e.getMessage());
        }
    }

    @Override
    public Path resolveAbsolute(String relativePath) {
        throw new BusinessException(ResultCode.FILE_MISSING, "OBS 模式不支持本地绝对路径");
    }

    @Override
    public Path downloadToTempFile(String relativePath) {
        String key = normalizeKey(relativePath);
        String ext = extractExtension(key);
        Path temp = null;
        try {
            temp = Files.createTempFile("music-obs-", ext.isEmpty() ? ".tmp" : DOT + ext);
            ObsObject object = obsClient.getObject(obsProperties.getBucket(), key);
            try (InputStream in = new BufferedInputStream(object.getObjectContent())) {
                Files.copy(in, temp, StandardCopyOption.REPLACE_EXISTING);
            }
            return temp;
        } catch (ObsException e) {
            log.error("OBS 对象下载失败：{} - {}", key, e.getErrorMessage(), e);
            deleteTempQuietly(temp);
            throw new BusinessException(ResultCode.FILE_MISSING, "文件读取失败");
        } catch (IOException e) {
            log.error("OBS 临时文件写入失败：{}", key, e);
            deleteTempQuietly(temp);
            throw new BusinessException(ResultCode.FILE_WRITE_FAILED, "文件读取失败");
        }
    }

    private void deleteTempQuietly(Path temp) {
        if (temp == null) {
            return;
        }
        try {
            Files.deleteIfExists(temp);
        } catch (IOException ignored) {
            log.warn("清理 OBS 失败任务的临时文件失败：{}", temp);
        }
    }

    @Override
    public void cleanupTempFile(Path path) {
        if (path == null) {
            return;
        }
        Path tempRoot = Paths.get(System.getProperty("java.io.tmpdir")).normalize();
        Path normalized = path.toAbsolutePath().normalize();
        if (!normalized.startsWith(tempRoot)) {
            return;
        }
        try {
            Files.deleteIfExists(normalized);
        } catch (IOException e) {
            log.warn("清理 OBS 临时文件失败：{} - {}", normalized, e.getMessage());
        }
    }

    @Override
    public String getSignedUrl(String relativePath) {
        if (!StringUtils.hasText(relativePath)) {
            return null;
        }
        return createSignedUrl(normalizeKey(relativePath), null);
    }

    @Override
    public String getSignedDownloadUrl(String relativePath, String downloadFileName) {
        if (!StringUtils.hasText(relativePath)) {
            return null;
        }
        Map<String, String> overrides = new LinkedHashMap<>();
        overrides.put("response-content-disposition", buildDownloadDisposition(downloadFileName));
        return createSignedUrl(normalizeKey(relativePath), overrides);
    }

    @Override
    public boolean isRemoteStorage() {
        return true;
    }

    @Override
    public String extractExtension(String originalFilename) {
        if (originalFilename == null) {
            return "";
        }
        int index = originalFilename.lastIndexOf('.');
        if (index < 0 || index == originalFilename.length() - 1) {
            return "";
        }
        return originalFilename.substring(index + 1).toLowerCase(Locale.ROOT);
    }

    @Override
    public long getUsableSpace() {
        return Long.MAX_VALUE;
    }

    @Override
    public long getTotalSpace() {
        return Long.MAX_VALUE;
    }

    private void validateSmallFile(MultipartFile file, long maxSize, String label) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException(ResultCode.FILE_EMPTY, label + "文件为空");
        }
        if (file.getSize() > maxSize) {
            throw new BusinessException(ResultCode.FILE_TOO_LARGE,
                    label + "文件不能超过 " + (maxSize / 1024 / 1024) + "MB");
        }
    }

    private void validateImage(MultipartFile file, long maxSize, String label) {
        validateSmallFile(file, maxSize, label);
        String ext = extractExtension(file.getOriginalFilename());
        if (!ALLOWED_IMAGE_EXTENSIONS.contains(ext)) {
            throw new BusinessException(ResultCode.UNSUPPORTED_TYPE,
                    label + "仅支持 jpg / jpeg / png / webp / gif 格式");
        }
    }

    private StoredFile upload(MultipartFile file, String subDir, String ext) {
        String fileName = IdUtil.fastSimpleUUID() + (ext.isEmpty() ? "" : DOT + ext);
        String datePath = LocalDate.now().format(DATE_DIR_FORMATTER);
        String key = subDir + StorageConstants.SEPARATOR + datePath + StorageConstants.SEPARATOR + fileName;

        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("MD5");
        } catch (NoSuchAlgorithmException e) {
            throw new BusinessException(ResultCode.FILE_WRITE_FAILED, "文件校验失败");
        }

        ObjectMetadata metadata = new ObjectMetadata();
        metadata.setContentLength(file.getSize());
        if (StringUtils.hasText(file.getContentType())) {
            metadata.setContentType(file.getContentType());
        }

        try (InputStream in = new DigestInputStream(file.getInputStream(), digest)) {
            PutObjectResult result = obsClient.putObject(obsProperties.getBucket(), key, in, metadata);
            if (result == null || !StringUtils.hasText(result.getObjectKey())) {
                throw new BusinessException(ResultCode.FILE_WRITE_FAILED, "OBS 上传失败");
            }
            String md5 = HexUtil.encodeHexStr(digest.digest());
            log.debug("OBS 上传成功：{} (md5={}, size={})", key, md5, file.getSize());
            return new StoredFile(fileName, key, md5, file.getSize());
        } catch (ObsException e) {
            log.error("OBS 上传失败：{} - {}", key, e.getErrorMessage(), e);
            throw new BusinessException(ResultCode.FILE_WRITE_FAILED, "文件上传失败");
        } catch (IOException e) {
            log.error("OBS 上传读取文件失败：{}", key, e);
            throw new BusinessException(ResultCode.FILE_WRITE_FAILED, "文件上传失败");
        }
    }

    private String createSignedUrl(String key, Map<String, String> overrideResponseParams) {
        TemporarySignatureRequest request = new TemporarySignatureRequest(
                HttpMethodEnum.GET, obsProperties.getSignedUrlExpirationSeconds());
        request.setBucketName(obsProperties.getBucket());
        request.setObjectKey(key);
        if (overrideResponseParams != null && !overrideResponseParams.isEmpty()) {
            Map<String, Object> queryParams = request.getQueryParams();
            queryParams.putAll(overrideResponseParams);
        }
        TemporarySignatureResponse response = obsClient.createTemporarySignature(request);
        return response.getSignedUrl();
    }

    private String buildDownloadDisposition(String downloadFileName) {
        String original = StringUtils.hasText(downloadFileName) ? downloadFileName : "download";
        String encoded = URLEncoder.encode(original, StandardCharsets.UTF_8).replace("+", "%20");
        String ascii = original.replaceAll("[^\\x20-\\x7E]", "_").replace("\"", "");
        return "attachment; filename=\"" + ascii + "\"; filename*=UTF-8''" + encoded;
    }

    private String normalizeKey(String relativePath) {
        if (!StringUtils.hasText(relativePath)) {
            throw new BusinessException(ResultCode.FILE_MISSING, "文件路径为空");
        }
        String cleaned = relativePath.replace("\\", "/");
        if (cleaned.startsWith("/") || cleaned.contains("..")) {
            log.warn("检测到非法 OBS 路径：{}", relativePath);
            throw new BusinessException(ResultCode.FILE_MISSING, "非法的文件路径");
        }
        return cleaned;
    }

    private boolean looksLikeAudio(MultipartFile file) {
        byte[] head = new byte[12];
        int n;
        try (InputStream in = file.getInputStream()) {
            n = in.read(head);
            if (n < 4) {
                return false;
            }
        } catch (Exception e) {
            return false;
        }
        return startsWith(head, new byte[]{'I', 'D', '3'})
                || (head[0] == (byte) 0xFF && (head[1] & 0xE0) == 0xE0)
                || (startsWith(head, new byte[]{'R', 'I', 'F', 'F'})
                    && head[8] == 'W' && head[9] == 'A' && head[10] == 'V' && head[11] == 'E')
                || startsWith(head, new byte[]{'O', 'g', 'g', 'S'})
                || startsWith(head, new byte[]{'f', 'L', 'a', 'C'})
                // 标准 MP4/M4A：前 4 字节是 box 长度，'ftyp' 在偏移 4，不是文件开头
                || (n >= 8 && head[4] == 'f' && head[5] == 't' && head[6] == 'y' && head[7] == 'p')
                || startsWith(head, new byte[]{(byte) 0xD0, (byte) 0xCF, (byte) 0x11, (byte) 0xE0});
    }

    private boolean startsWith(byte[] data, byte[] prefix) {
        for (int i = 0; i < prefix.length; i++) {
            if (i >= data.length || data[i] != prefix[i]) {
                return false;
            }
        }
        return true;
    }

    private class ObsResource extends AbstractResource {
        private final String key;

        private ObsResource(String key) {
            this.key = key;
        }

        @Override
        public String getDescription() {
            return "OBS object: obs://" + obsProperties.getBucket() + "/" + key;
        }

        @Override
        public String getFilename() {
            int index = key.lastIndexOf('/');
            return index >= 0 ? key.substring(index + 1) : key;
        }

        @Override
        public InputStream getInputStream() throws IOException {
            try {
                return new BufferedInputStream(obsClient.getObject(obsProperties.getBucket(), key).getObjectContent());
            } catch (ObsException e) {
                throw new IOException("OBS 对象读取失败：" + key, e);
            }
        }

        @Override
        public long contentLength() throws IOException {
            try {
                return obsClient.getObjectMetadata(obsProperties.getBucket(), key).getContentLength();
            } catch (ObsException e) {
                throw new IOException("OBS 对象大小读取失败：" + key, e);
            }
        }

        @Override
        public boolean exists() {
            try {
                return obsClient.doesObjectExist(obsProperties.getBucket(), key);
            } catch (ObsException e) {
                return false;
            }
        }
    }
}
