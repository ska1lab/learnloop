package cn.learnloop.module.infra.service.file;

import cn.learnloop.module.infra.dal.dataobject.InfraFileDO;

public interface InfraFileService {

    InfraFileDO upload(Long uploaderId, Long courseId, String originalName, String contentType, byte[] content);

    InfraFileDO getFileMeta(Long id);

    byte[] download(Long id);

    void delete(Long id);
}
