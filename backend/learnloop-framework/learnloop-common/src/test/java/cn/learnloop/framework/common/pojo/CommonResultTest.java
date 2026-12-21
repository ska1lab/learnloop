package cn.learnloop.framework.common.pojo;

import cn.learnloop.framework.common.exception.ServiceException;
import cn.learnloop.framework.common.exception.enums.GlobalErrorCodeConstants;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CommonResultTest {

    @Test
    void successResultHasZeroCode() {
        CommonResult<String> result = CommonResult.success("ok");
        assertTrue(result.isSuccess());
        assertEquals(0, result.getCode());
        assertEquals("ok", result.getData());
        assertEquals("", result.getMsg());
    }

    @Test
    void errorResultCopiesErrorCodeAndMessage() {
        ServiceException ex = new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "参数非法");
        CommonResult<Void> result = CommonResult.error(ex);
        assertFalse(result.isSuccess());
        assertEquals(400, result.getCode());
        assertEquals("参数非法", result.getMsg());
        assertNull(result.getData());
    }

    @Test
    void errorResultRejectsZeroCode() {
        assertThrows(IllegalArgumentException.class, () -> CommonResult.error(0, "should fail"));
    }

    @Test
    void pageResultDefaultsToEmptyListAndZeroTotal() {
        PageResult<String> empty = PageResult.empty();
        assertEquals(List.of(), empty.getList());
        assertEquals(0L, empty.getTotal());
    }
}
