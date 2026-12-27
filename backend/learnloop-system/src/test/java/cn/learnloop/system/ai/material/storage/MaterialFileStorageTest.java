package cn.learnloop.system.ai.material.storage;

import cn.learnloop.common.exception.ErrorCode;
import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.MaterialErrorCodeConstants;
import cn.learnloop.system.ai.material.domain.enums.MaterialFileFormat;
import cn.learnloop.system.ai.material.service.MaterialRules;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MaterialFileStorageTest {

    @TempDir
    Path tempDir;

    private MaterialProperties properties;
    private MaterialFileStorage storage;

    @BeforeEach
    void setUp() {
        properties = new MaterialProperties();
        properties.setStorageDir(tempDir.resolve("root/../root").toString());
        storage = new MaterialFileStorage(properties);
    }

    @Test
    void stageComputesShaAndSizeThenCommitMovesAtomicallyIntoShard() throws IOException {
        byte[] content = "hello material".getBytes(StandardCharsets.UTF_8);
        StagedMaterialFile staged = storage.stage(new ByteArrayInputStream(content), MaterialFileFormat.TXT);

        assertEquals(content.length, staged.sizeBytes());
        assertEquals(MaterialFileFormat.TXT, staged.format());
        assertEquals(MaterialRules.sha256Hex(new String(content, StandardCharsets.UTF_8)), staged.sha256());
        assertTrue(Files.isRegularFile(staged.path()));
        assertTrue(staged.path().startsWith(tempDir.resolve("root").toAbsolutePath().normalize()));

        StoredMaterialFile stored = storage.commit(staged);
        assertNull(storage.resolveObject(staged.path().getFileName().toString()));
        assertFalse(Files.exists(staged.path()));
        assertNotNull(storage.findExistingObject(stored.storageKey()));
        Path object = storage.resolveObject(stored.storageKey());
        assertNotNull(object);
        assertTrue(object.startsWith(tempDir.resolve("root").toAbsolutePath().normalize().resolve("objects")));
        assertEquals(stored.storageKey().substring(0, 2), object.getParent().getFileName().toString());
        try (InputStream in = storage.open(object)) {
            assertArrayEquals(content, in.readAllBytes());
        }
        assertTrue(storage.exists(stored.storageKey()));
        assertTrue(storage.deleteStored(stored.storageKey()));
        assertFalse(storage.deleteStored(stored.storageKey()));
        assertFalse(storage.exists(stored.storageKey()));
    }

    @Test
    void stageRejectsEmptyOversizeAndNullInputsAndCleansStaging() throws IOException {
        assertCode(MaterialErrorCodeConstants.MATERIAL_FILE_EMPTY,
                () -> storage.stage(new ByteArrayInputStream(new byte[0]), MaterialFileFormat.PDF));
        assertCode(MaterialErrorCodeConstants.MATERIAL_FILE_REQUIRED,
                () -> storage.stage(null, MaterialFileFormat.PDF));
        assertCode(MaterialErrorCodeConstants.MATERIAL_FILE_REQUIRED,
                () -> storage.stage(new ByteArrayInputStream(new byte[]{1}), null));

        byte[] oversize = new byte[(int) MaterialFileFormat.TXT.maxBytes() + 1];
        oversize[0] = 'a';
        assertCode(MaterialErrorCodeConstants.MATERIAL_FILE_TOO_LARGE,
                () -> storage.stage(new ByteArrayInputStream(oversize), MaterialFileFormat.TXT));

        Path stagingDir = tempDir.resolve("root").resolve("staging");
        assertTrue(Files.isDirectory(stagingDir));
        try (var entries = Files.list(stagingDir)) {
            assertEquals(0, entries.count());
        }
    }

    @Test
    void stagingAcceptsExactMaximumSize() {
        byte[] exact = new byte[(int) MaterialFileFormat.TXT.maxBytes()];
        exact[0] = 'a';
        StagedMaterialFile staged = storage.stage(new ByteArrayInputStream(exact), MaterialFileFormat.TXT);
        assertEquals(exact.length, staged.sizeBytes());
        storage.deleteStaged(staged);
    }

    @Test
    void resolveObjectRejectsPathTraversalAndMalformedKeys() {
        assertNull(storage.resolveObject(null));
        assertNull(storage.resolveObject(""));
        assertNull(storage.resolveObject("../etc/passwd"));
        assertNull(storage.resolveObject("not-a-uuid"));
        assertNull(storage.resolveObject(UUID.randomUUID().toString().toUpperCase()));
        assertNull(storage.resolveObject(UUID.randomUUID() + "/../x"));
        assertNull(storage.findExistingObject("../../outside"));
        assertFalse(storage.deleteStored("../anything"));
        assertFalse(storage.deleteStored(null));
        String valid = UUID.randomUUID().toString();
        Path resolved = storage.resolveObject(valid);
        assertNotNull(resolved);
        assertTrue(resolved.startsWith(tempDir.resolve("root").toAbsolutePath().normalize().resolve("objects")));
        assertNull(storage.findExistingObject(valid));
    }

    @Test
    void listStoredOlderThanFiltersByCutoffShardAndRegularFiles() throws IOException {
        StoredMaterialFile old = commitText("old");
        StoredMaterialFile fresh = commitText("fresh");
        Instant now = Instant.now();
        Instant oldTime = now.minus(2, ChronoUnit.DAYS);
        Files.setLastModifiedTime(storage.resolveObject(old.storageKey()), FileTime.from(oldTime));
        Files.setLastModifiedTime(storage.resolveObject(fresh.storageKey()), FileTime.from(now));

        Path objectsDir = tempDir.resolve("root").resolve("objects");
        Files.createDirectories(objectsDir.resolve("zz"));
        Files.writeString(objectsDir.resolve("zz").resolve("not-a-valid-key.txt"), "junk",
                StandardCharsets.UTF_8);
        Files.writeString(objectsDir.resolve("zz").resolve(UUID.randomUUID().toString()), "wrong shard",
                StandardCharsets.UTF_8);

        List<StoredObjectInfo> older = storage.listStoredOlderThan(now.minus(1, ChronoUnit.DAYS));
        assertEquals(1, older.size());
        assertEquals(old.storageKey(), older.get(0).storageKey());
        assertTrue(older.get(0).lastModified().isBefore(now.minus(1, ChronoUnit.DAYS)));

        assertTrue(storage.listStoredOlderThan(now.minus(3, ChronoUnit.DAYS)).isEmpty());
        assertTrue(storage.listStoredOlderThan(now.plus(1, ChronoUnit.DAYS)).stream()
                .anyMatch(info -> info.storageKey().equals(fresh.storageKey())));
    }

    @Test
    void purgeStagingOlderThanRemovesOnlyOldStagingFiles() throws IOException {
        StagedMaterialFile old = storage.stage(new ByteArrayInputStream("old".getBytes(StandardCharsets.UTF_8)),
                MaterialFileFormat.TXT);
        StagedMaterialFile fresh = storage.stage(new ByteArrayInputStream("fresh".getBytes(StandardCharsets.UTF_8)),
                MaterialFileFormat.TXT);
        Instant now = Instant.now();
        Files.setLastModifiedTime(old.path(), FileTime.from(now.minus(2, ChronoUnit.DAYS)));
        Files.setLastModifiedTime(fresh.path(), FileTime.from(now));

        int deleted = storage.purgeStagingOlderThan(now.minus(1, ChronoUnit.DAYS));
        assertEquals(1, deleted);
        assertFalse(Files.exists(old.path()));
        assertTrue(Files.exists(fresh.path()));
        storage.deleteStaged(fresh);
        assertFalse(Files.exists(fresh.path()));
    }

    @Test
    void storageWithMissingRootReturnsEmptyListsAndZeroCleanup() {
        MaterialProperties absent = new MaterialProperties();
        absent.setStorageDir(tempDir.resolve("does-not-exist").toString());
        MaterialFileStorage absentStorage = new MaterialFileStorage(absent);
        assertTrue(absentStorage.listStoredOlderThan(Instant.now()).isEmpty());
        assertEquals(0, absentStorage.purgeStagingOlderThan(Instant.now()));
    }

    private StoredMaterialFile commitText(String text) {
        StagedMaterialFile staged = storage.stage(
                new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)), MaterialFileFormat.TXT);
        return storage.commit(staged);
    }

    private static void assertCode(ErrorCode expected, Runnable action) {
        ServiceException ex = assertThrows(ServiceException.class, action::run);
        assertEquals(expected.code(), ex.getCode());
    }
}
