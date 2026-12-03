package cn.iocoder.yudao.module.infra.service.file;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.test.core.ut.BaseMockitoUnitTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static cn.iocoder.yudao.module.infra.enums.ErrorCodeConstants.FILE_DIRECTORY_NOT_ALLOWED;
import static org.junit.jupiter.api.Assertions.*;

/**
 * L199：presigned-url 目录白名单与规范化拦截
 */
class FilePresignedDirectoryTest extends BaseMockitoUnitTest {

    private FileServiceImpl fileService;

    @BeforeEach
    void setUp() {
        fileService = new FileServiceImpl();
        ReflectionTestUtils.setField(fileService, "allowedDirectories",
                "avatar,attachment,knowledge,editor-default,editor-default-image,editor-default-video,erp,mes,mall");
        ReflectionTestUtils.setField(fileService, "defaultDirectory", "attachment");
    }

    @Test
    @DisplayName("合法目录通过并规范化")
    void testAllowed() {
        assertEquals("avatar", fileService.validatePresignedDirectory("avatar"));
        assertEquals("knowledge/2026", fileService.validatePresignedDirectory("knowledge/2026"));
        assertEquals("editor-default-image", fileService.validatePresignedDirectory("editor-default-image"));
    }

    @Test
    @DisplayName("空、根、..、编码绕过、反斜杠、绝对路径、白名单外一律拒绝")
    void testRejected() {
        assertRejected("/");
        assertRejected("../etc");
        assertRejected("avatar/../../etc");
        assertRejected("%2e%2e/etc");
        assertRejected("%252e%252e/etc");
        assertRejected("avatar\\..\\etc");
        assertRejected("/etc/passwd");
        assertRejected("C:/temp");
        assertRejected("other-dir");
    }

    @Test
    @DisplayName("client 模式空目录：使用安全默认 attachment，仍经过白名单校验")
    void testBlankUsesSafeDefault() {
        assertEquals("attachment", fileService.validatePresignedDirectory(null));
        assertEquals("attachment", fileService.validatePresignedDirectory("  "));
    }

    private void assertRejected(String directory) {
        ServiceException ex = assertThrows(ServiceException.class,
                () -> fileService.validatePresignedDirectory(directory));
        assertEquals(FILE_DIRECTORY_NOT_ALLOWED.getCode(), ex.getCode());
    }
}