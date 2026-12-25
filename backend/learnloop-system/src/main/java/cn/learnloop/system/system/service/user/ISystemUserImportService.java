package cn.learnloop.system.system.service.user;

import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.system.domain.vo.UserImportResultVO;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;
import org.springframework.web.multipart.MultipartFile;

public interface ISystemUserImportService {
    UserImportResultVO importUsers(LoginUser actor, MultipartFile file, HttpRequestMeta meta, String path);
}
