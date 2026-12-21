package cn.learnloop.module.infra.service.file;

import cn.learnloop.framework.common.exception.ServiceException;
import cn.learnloop.module.infra.dal.dataobject.InfraFileDO;
import cn.learnloop.module.infra.dal.mapper.InfraFileMapper;
import cn.learnloop.module.infra.enums.InfraErrorCodeConstants;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class InfraFileServiceImplTest {

    @Mock
    private InfraFileMapper fileMapper;

    @TempDir
    Path tempDir;

    private InfraFileServiceImpl createService(long maxBytes) {
        FileStorageProperties props = new FileStorageProperties();
        props.setBasePath(tempDir.toString());
        props.setMaxSizeBytes(maxBytes);
        return new InfraFileServiceImpl(fileMapper, new LocalFileStorageClient(props), props);
    }

    @Test
    void uploadValidPdfStoresFileAndPersistsMeta() {
        InfraFileServiceImpl service = createService(1024 * 1024);
        byte[] content = "hello pdf".getBytes(StandardCharsets.UTF_8);

        InfraFileDO meta = service.upload(1L, 100L, "notes.pdf", "application/pdf", content);

        assertEquals(100L, meta.getCourseId());
        assertEquals("notes.pdf", meta.getOriginalName());
        assertEquals(content.length, meta.getSizeBytes());
        assertFalse(meta.getSha256().isBlank());
        verify(fileMapper).insert(any(InfraFileDO.class));
    }

    @Test
    void uploadRejectsEmptyDisallowedTypeAndOversizedFiles() {
        InfraFileServiceImpl service = createService(5);

        assertEquals(InfraErrorCodeConstants.FILE_EMPTY.code(),
                assertThrows(ServiceException.class,
                        () -> service.upload(1L, null, "a.pdf", "application/pdf", new byte[0])).getCode());

        assertEquals(InfraErrorCodeConstants.FILE_TYPE_NOT_ALLOWED.code(),
                assertThrows(ServiceException.class,
                        () -> service.upload(1L, null, "evil.sh", "text/plain", "hi".getBytes())).getCode());

        assertEquals(InfraErrorCodeConstants.FILE_SIZE_EXCEEDED.code(),
                assertThrows(ServiceException.class,
                        () -> service.upload(1L, null, "big.pdf", "application/pdf", "123456".getBytes())).getCode());
    }

    @Test
    void localStorageBlocksPathTraversal() {
        FileStorageProperties props = new FileStorageProperties();
        props.setBasePath(tempDir.toString());
        LocalFileStorageClient client = new LocalFileStorageClient(props);

        assertThrows(ServiceException.class, () -> client.store("../escape.txt", "x".getBytes()));
    }
}
