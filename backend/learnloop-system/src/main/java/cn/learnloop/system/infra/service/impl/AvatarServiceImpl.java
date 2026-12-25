package cn.learnloop.system.infra.service.impl;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.common.exception.enums.SystemErrorCodeConstants;
import cn.learnloop.system.system.domain.enums.UserStatus;
import cn.learnloop.system.system.mapper.SysPermissionMapper;
import cn.learnloop.system.system.mapper.SysSessionMapper;
import cn.learnloop.system.infra.service.AvatarReference;
import cn.learnloop.system.infra.service.IAvatarService;
import cn.learnloop.system.system.domain.entity.SysUser;
import cn.learnloop.system.system.domain.enums.AuditEventType;
import cn.learnloop.system.system.mapper.SysRoleMapper;
import cn.learnloop.system.system.mapper.SysUserMapper;
import cn.learnloop.system.system.service.auth.AuditLogService;
import cn.learnloop.system.system.service.user.ManagementScopeGuard;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class AvatarServiceImpl implements IAvatarService {
    private final SysUserMapper users;
    private final SysRoleMapper roles;
    private final SysPermissionMapper permissions;
    private final SysSessionMapper sessions;
    private final ManagementScopeGuard guard;
    private final AuditLogService audit;
    private final TransactionTemplate transactions;

    @Value("${learnloop.avatar.storage-dir}")
    private String directory;

    private SysUser authorize(Target target, boolean lock) {
        if (target.managedId() != null) {
            guard.requireAnyScope(target.actor(), target.meta(), target.path());
        }
        SysUser user = lock ? users.selectByIdForUpdate(target.id()) : users.selectById(target.id());
        if (user == null) {
            throw new ServiceException(SystemErrorCodeConstants.USER_NOT_FOUND);
        }
        if (target.managedId() != null && !guard.canManageTarget(target.actor(), user.getUserType(),
                roles.selectRoleCodesByUserIdFresh(target.id()))) {
            if (lock) {
                throw new ScopeChanged();
            }
            throw guard.scopeDenied(target.actor(), target.id(), target.meta(), target.path(), user.getUserType());
        }
        return user;
    }

    // 解码期间会话可能被撤销。按用户 ID 升序加锁，避免两个管理员互改时锁序相反。
    private SysUser lockAndAuthorize(Target target) {
        var actor = target.actor();
        Long actorId = actor.getUserId();
        boolean targetFirst = target.id() < actorId;
        SysUser user = targetFirst ? authorize(target, true) : null;
        SysUser current = users.selectByIdForUpdate(actorId);
        if (!targetFirst) {
            user = target.managedId() == null ? current : authorize(target, true);
        }
        var session = sessions.selectByIdForUpdate(actor.getSessionId());
        if (current == null || !UserStatus.ENABLED.getCode().equals(current.getStatus())
                || !actor.getUserType().equals(current.getUserType())
                || session == null || !actorId.equals(session.getUserId()) || session.getRevokedAt() != null
                || !session.getExpiresAt().isAfter(LocalDateTime.now(ZoneOffset.UTC))) {
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        }
        if (target.managedId() != null && (!roles.selectRoleCodesByUserIdFresh(actorId).contains("admin")
                || !permissions.selectPermissionCodesByUserId(actorId).contains("system:user:update"))) {
            throw new ScopeChanged();
        }
        return user;
    }

    @Override
    public String upload(Target target, MultipartFile file) {
        authorize(target, false);
        byte[] png = AvatarImages.normalize(file);
        String key = UUID.randomUUID().toString();
        try {
            return transactions.execute(status -> {
                SysUser user = lockAndAuthorize(target);
                save(key, png, user.getAvatarUrl());
                var actor = target.actor();
                LocalDateTime updatedAt = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
                if (users.updateAvatar(target.id(), key, actor.getUserId().toString(), updatedAt) != 1) {
                    throw new ServiceException(SystemErrorCodeConstants.USER_NOT_FOUND);
                }
                audit.recordInCurrentTx(AuditEventType.USER_UPDATED, actor.getUserId(), target.id(),
                        actor.getSessionId(), actor.getClientType(), AuditLogService.sanitizeIp(target.meta().clientIp()),
                        true, "AVATAR_UPDATED", Map.of("updatedFields", "avatarUrl"));
                return target.managedId() == null ? AvatarReference.personal(user.getUserType(), key)
                        : AvatarReference.managed(target.id(), key);
            });
        } catch (ScopeChanged ex) {
            // 释放行锁与连接后独立审计。
            throw guard.scopeDenied(target.actor(), target.id(), target.meta(), target.path(), null);
        }
    }

    @Override
    public byte[] read(Target target, String version) {
        String key = authorize(target, false).getAvatarUrl();
        if (!AvatarReference.valid(key) || (version != null && !version.equals(key))) {
            return null;
        }
        try (var stream = Files.newInputStream(path(key), LinkOption.NOFOLLOW_LINKS)) {
            return stream.readAllBytes();
        } catch (NoSuchFileException ex) {
            return null;
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    private Path path(String key) {
        if (!AvatarReference.valid(key)) {
            throw new IllegalArgumentException("无效头像标识");
        }
        return Path.of(directory).toAbsolutePath().normalize().resolve(key + ".png");
    }

    private void save(String key, byte[] png, String previous) {
        Path file = path(key);
        try {
            Files.createDirectories(file.getParent());
            try (var output = Files.newOutputStream(file, StandardOpenOption.CREATE_NEW)) {
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override
                    public void afterCompletion(int status) {
                        if (status == STATUS_COMMITTED) {
                            remove(previous);
                        } else if (status == STATUS_ROLLED_BACK) {
                            remove(key);
                        }
                    }
                });
                output.write(png);
            }
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    private void remove(String key) {
        if (AvatarReference.valid(key)) {
            try {
                Files.deleteIfExists(path(key));
            } catch (IOException ex) {
                log.warn("旧头像清理失败，需检查头像目录权限");
            }
        }
    }

    private static final class ScopeChanged extends RuntimeException {
    }
}
