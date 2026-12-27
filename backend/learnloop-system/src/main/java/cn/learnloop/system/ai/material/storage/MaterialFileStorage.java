package cn.learnloop.system.ai.material.storage;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.MaterialErrorCodeConstants;
import cn.learnloop.system.ai.material.domain.enums.MaterialFileFormat;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * 课程资料私有原件存储：先流式写入暂存目录并计算大小/SHA-256，校验通过后原子移入
 * {@code objects/<前两位>/<storageKey>}。存储键与用户文件名完全分离，路径永不暴露给接口。
 */
@Slf4j
@Component
public class MaterialFileStorage {

    private static final Pattern STORAGE_KEY_PATTERN =
            Pattern.compile("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$");
    private static final int COPY_BUFFER = 64 * 1024;

    private final Path rootDir;
    private final Path stagingDir;
    private final Path objectsDir;

    public MaterialFileStorage(MaterialProperties properties) {
        this.rootDir = Paths.get(properties.getStorageDir()).toAbsolutePath().normalize();
        this.stagingDir = rootDir.resolve("staging");
        this.objectsDir = rootDir.resolve("objects");
    }

    /**
     * 流式写入暂存文件，边写边计算 SHA-256 并强制该格式单文件上限。
     */
    public StagedMaterialFile stage(InputStream input, MaterialFileFormat format) {
        if (input == null || format == null) {
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_FILE_REQUIRED);
        }
        ensureDir(stagingDir);
        Path temp = null;
        try {
            temp = Files.createTempFile(stagingDir, "stage-", ".part");
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            long total = 0;
            try (OutputStream out = Files.newOutputStream(temp)) {
                byte[] buffer = new byte[COPY_BUFFER];
                int n;
                while ((n = input.read(buffer)) != -1) {
                    if (n == 0) {
                        continue;
                    }
                    total += n;
                    if (total > format.maxBytes()) {
                        throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_FILE_TOO_LARGE);
                    }
                    digest.update(buffer, 0, n);
                    out.write(buffer, 0, n);
                }
            }
            if (total == 0) {
                throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_FILE_EMPTY);
            }
            String sha256 = HexFormat.of().formatHex(digest.digest());
            return new StagedMaterialFile(temp, sha256, total, format);
        } catch (ServiceException ex) {
            deleteQuietly(temp);
            throw ex;
        } catch (IOException ex) {
            deleteQuietly(temp);
            log.warn("[material-storage][stage failed err={}]", ex.getClass().getSimpleName());
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_FILE_INVALID);
        } catch (NoSuchAlgorithmException ex) {
            deleteQuietly(temp);
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    /**
     * 原子移入最终对象路径；失败时删除暂存文件并返回文件不可用错误。
     */
    public StoredMaterialFile commit(StagedMaterialFile staged) {
        if (staged == null || staged.path() == null) {
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_FILE_REQUIRED);
        }
        String storageKey = UUID.randomUUID().toString();
        Path targetDir = objectsDir.resolve(shard(storageKey));
        Path target = targetDir.resolve(storageKey);
        try {
            ensureDir(targetDir);
            try {
                Files.move(staged.path(), target, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ex) {
                Files.move(staged.path(), target);
            }
            return new StoredMaterialFile(storageKey, target);
        } catch (IOException ex) {
            deleteQuietly(staged.path());
            log.warn("[material-storage][commit failed err={}]", ex.getClass().getSimpleName());
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_FILE_INVALID);
        }
    }

    public void deleteStaged(StagedMaterialFile staged) {
        if (staged != null) {
            deleteQuietly(staged.path());
        }
    }

    /**
     * 解析并校验服务端存储键；非法格式或越界路径一律返回 null。
     */
    public Path resolveObject(String storageKey) {
        if (storageKey == null || !STORAGE_KEY_PATTERN.matcher(storageKey).matches()) {
            return null;
        }
        Path candidate = objectsDir.resolve(shard(storageKey)).resolve(storageKey).normalize();
        if (!candidate.startsWith(objectsDir)) {
            return null;
        }
        return candidate;
    }

    /**
     * 仅当存在且为普通文件（不跟随符号链接）时返回路径，否则返回 null。
     */
    public Path findExistingObject(String storageKey) {
        Path path = resolveObject(storageKey);
        if (path == null) {
            return null;
        }
        try {
            if (Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
                return path;
            }
            return null;
        } catch (SecurityException ex) {
            return null;
        }
    }

    public boolean exists(String storageKey) {
        return findExistingObject(storageKey) != null;
    }

    public InputStream open(Path objectPath) throws IOException {
        return Files.newInputStream(objectPath, LinkOption.NOFOLLOW_LINKS);
    }

    /**
     * 幂等删除对象；返回是否实际删除了文件。符号链接/非法键不会被删除。
     */
    public boolean deleteStored(String storageKey) {
        Path path = resolveObject(storageKey);
        if (path == null) {
            return false;
        }
        try {
            if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
                return false;
            }
            return Files.deleteIfExists(path);
        } catch (IOException ex) {
            log.warn("[material-storage][delete failed err={}]", ex.getClass().getSimpleName());
            return false;
        }
    }

    /**
     * 枚举最后修改时间早于给定时刻的私有对象，供无引用孤立文件清理使用。
     */
    public List<StoredObjectInfo> listStoredOlderThan(Instant cutoff) {
        List<StoredObjectInfo> result = new ArrayList<>();
        if (!Files.isDirectory(objectsDir, LinkOption.NOFOLLOW_LINKS)) {
            return result;
        }
        try (DirectoryStream<Path> shards = Files.newDirectoryStream(objectsDir)) {
            for (Path shard : shards) {
                if (!Files.isDirectory(shard, LinkOption.NOFOLLOW_LINKS)) {
                    continue;
                }
                String shardName = shard.getFileName().toString();
                if (shardName.length() != 2) {
                    continue;
                }
                try (DirectoryStream<Path> files = Files.newDirectoryStream(shard)) {
                    for (Path file : files) {
                        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
                        if (!STORAGE_KEY_PATTERN.matcher(name).matches() || !name.startsWith(shardName)) {
                            continue;
                        }
                        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
                            continue;
                        }
                        Instant modified = Files.getLastModifiedTime(file, LinkOption.NOFOLLOW_LINKS).toInstant();
                        if (modified.isBefore(cutoff)) {
                            result.add(new StoredObjectInfo(name, modified));
                        }
                    }
                }
            }
        } catch (IOException ex) {
            log.warn("[material-storage][list objects failed err={}]", ex.getClass().getSimpleName());
        }
        return result;
    }

    /**
     * 清理超过保留时间的暂存残留文件（进程崩溃/补偿失败遗留）。
     */
    public int purgeStagingOlderThan(Instant cutoff) {
        if (!Files.isDirectory(stagingDir, LinkOption.NOFOLLOW_LINKS)) {
            return 0;
        }
        int deleted = 0;
        try (DirectoryStream<Path> files = Files.newDirectoryStream(stagingDir)) {
            for (Path file : files) {
                if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
                    continue;
                }
                Instant modified = Files.getLastModifiedTime(file, LinkOption.NOFOLLOW_LINKS).toInstant();
                if (modified.isBefore(cutoff) && Files.deleteIfExists(file)) {
                    deleted++;
                }
            }
        } catch (IOException ex) {
            log.warn("[material-storage][purge staging failed err={}]", ex.getClass().getSimpleName());
        }
        return deleted;
    }

    private void ensureDir(Path dir) {
        try {
            Files.createDirectories(dir);
        } catch (IOException ex) {
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_FILE_INVALID);
        }
    }

    private static String shard(String storageKey) {
        return storageKey.substring(0, 2);
    }

    private static void deleteQuietly(Path path) {
        if (path == null) {
            return;
        }
        try {
            Files.deleteIfExists(path);
        } catch (IOException ignored) {
            // best effort cleanup; maintenance removes stale staging files later
        }
    }
}
