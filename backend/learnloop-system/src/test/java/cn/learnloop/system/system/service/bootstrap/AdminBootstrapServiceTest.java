package cn.learnloop.system.system.service.bootstrap;

import cn.learnloop.system.system.domain.entity.SysRole;
import cn.learnloop.system.system.domain.entity.SysUser;
import cn.learnloop.system.system.mapper.SysRoleMapper;
import cn.learnloop.system.system.mapper.SysUserMapper;
import cn.learnloop.system.system.mapper.SysUserRoleMapper;
import cn.learnloop.system.system.service.auth.PasswordPolicyValidator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AdminBootstrapServiceTest {

    @Mock
    private SysUserMapper sysUserMapper;
    @Mock
    private SysRoleMapper sysRoleMapper;
    @Mock
    private SysUserRoleMapper sysUserRoleMapper;

    private PasswordEncoder passwordEncoder;
    private PasswordPolicyValidator passwordPolicyValidator;
    private AdminBootstrapProperties properties;
    private AdminBootstrapService service;

    @BeforeEach
    void setUp() {
        passwordEncoder = new BCryptPasswordEncoder(4);
        passwordPolicyValidator = new PasswordPolicyValidator();
        properties = new AdminBootstrapProperties();
        service = new AdminBootstrapService(
                sysUserMapper, sysRoleMapper, sysUserRoleMapper, passwordEncoder, passwordPolicyValidator, properties);
    }

    @Test
    void skipsWhenFormalIndependentAdminAlreadyExistsWithoutOverwritingPassword() {
        properties.setUsername("root_admin");
        properties.setPassword("ShouldNeverBeUsed-12345!");
        when(sysUserMapper.countFormalIndependentAdmins()).thenReturn(1L);

        boolean created = service.initializeIfAbsent();

        assertFalse(created);
        verify(sysUserMapper, never()).insert(any(SysUser.class));
        verify(sysUserRoleMapper, never()).insertIgnore(any(), any());
    }

    @Test
    void skipsWhenNoAdminExistsAndEnvVarsUnset() {
        when(sysUserMapper.countFormalIndependentAdmins()).thenReturn(0L);

        boolean created = service.initializeIfAbsent();

        assertFalse(created);
        verify(sysUserMapper, never()).insert(any(SysUser.class));
    }

    @Test
    void failsFastOnPartialConfiguration() {
        properties.setUsername("root_admin");
        properties.setPassword("");
        when(sysUserMapper.countFormalIndependentAdmins()).thenReturn(0L);

        assertThrows(IllegalStateException.class, () -> service.initializeIfAbsent());
        verify(sysUserMapper, never()).insert(any(SysUser.class));
    }

    @Test
    void failsFastOnWeakOrShortBootstrapPassword() {
        properties.setUsername("root_admin");
        properties.setPassword("short");
        when(sysUserMapper.countFormalIndependentAdmins()).thenReturn(0L);

        assertThrows(IllegalStateException.class, () -> service.initializeIfAbsent());
        verify(sysUserMapper, never()).insert(any(SysUser.class));

        properties.setPassword("password1234567");
        assertThrows(IllegalStateException.class, () -> service.initializeIfAbsent());
        verify(sysUserMapper, never()).insert(any(SysUser.class));
    }

    @Test
    void failsWhenUsernameConflictsWithExistingAccount() {
        properties.setUsername("  ExistingAdmin  ");
        properties.setPassword("StrongPassphrase-12345!");
        when(sysUserMapper.countFormalIndependentAdmins()).thenReturn(0L);
        when(sysUserMapper.selectByNormalizedUsername("ExistingAdmin")).thenReturn(new SysUser());

        assertThrows(IllegalStateException.class, () -> service.initializeIfAbsent());
        verify(sysUserMapper, never()).insert(any(SysUser.class));
    }

    @Test
    void createsFormalIndependentAdminEvenWhenOnlyDemoAdminExists() {
        properties.setUsername("  00Admin  ");
        properties.setPassword("InitAdminPassphrase-98765!");
        properties.setRealName("初始管理员");
        // countFormalIndependentAdmins excludes creator='demo-seed'
        when(sysUserMapper.countFormalIndependentAdmins()).thenReturn(0L);
        when(sysUserMapper.selectByNormalizedUsername("00Admin")).thenReturn(null);
        SysRole adminRole = new SysRole();
        adminRole.setId(3L);
        adminRole.setRoleCode("admin");
        when(sysRoleMapper.selectByRoleCode("admin")).thenReturn(adminRole);
        doAnswer(invocation -> {
            SysUser u = invocation.getArgument(0);
            u.setId(100L);
            return 1;
        }).when(sysUserMapper).insert(any(SysUser.class));

        boolean created = service.initializeIfAbsent();

        assertTrue(created);
        ArgumentCaptor<SysUser> captor = ArgumentCaptor.forClass(SysUser.class);
        verify(sysUserMapper).insert(captor.capture());
        SysUser saved = captor.getValue();
        assertEquals("00Admin", saved.getUsername());
        assertEquals("admin", saved.getUserType());
        assertEquals("ENABLED", saved.getStatus());
        assertEquals("bootstrap", saved.getCreator());
        assertEquals(1L, saved.getCredentialVersion());
        assertNotEquals("InitAdminPassphrase-98765!", saved.getPasswordHash());
        assertTrue(passwordEncoder.matches("InitAdminPassphrase-98765!", saved.getPasswordHash()));
        verify(sysUserRoleMapper).insertIgnore(100L, 3L);
    }
}
