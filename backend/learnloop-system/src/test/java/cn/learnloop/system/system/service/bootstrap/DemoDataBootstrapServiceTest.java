package cn.learnloop.system.system.service.bootstrap;

import cn.learnloop.system.system.domain.entity.SysRole;
import cn.learnloop.system.system.domain.entity.SysStudentProfile;
import cn.learnloop.system.system.domain.entity.SysTeacherProfile;
import cn.learnloop.system.system.domain.entity.SysUser;
import cn.learnloop.system.system.mapper.SysRoleMapper;
import cn.learnloop.system.system.mapper.SysStudentProfileMapper;
import cn.learnloop.system.system.mapper.SysTeacherProfileMapper;
import cn.learnloop.system.system.mapper.SysUserMapper;
import cn.learnloop.system.system.mapper.SysUserRoleMapper;
import cn.learnloop.system.system.service.auth.PasswordPolicyValidator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DemoDataBootstrapServiceTest {

    @Mock
    private SysUserMapper sysUserMapper;
    @Mock
    private SysStudentProfileMapper sysStudentProfileMapper;
    @Mock
    private SysTeacherProfileMapper sysTeacherProfileMapper;
    @Mock
    private SysRoleMapper sysRoleMapper;
    @Mock
    private SysUserRoleMapper sysUserRoleMapper;

    private DemoDataProperties properties;
    private DemoDataBootstrapService service;

    @BeforeEach
    void setUp() {
        properties = new DemoDataProperties();
        service = new DemoDataBootstrapService(
                sysUserMapper,
                sysStudentProfileMapper,
                sysTeacherProfileMapper,
                sysRoleMapper,
                sysUserRoleMapper,
                new BCryptPasswordEncoder(4),
                new PasswordPolicyValidator(),
                properties
        );
    }

    @Test
    void rejectsBlankPassword() {
        properties.setEnabled(true);
        properties.setPassword("");

        assertThrows(IllegalStateException.class, () -> service.seedDemoUsers());
    }

    @Test
    void rejectsWeakDemoPassword() {
        properties.setEnabled(true);
        properties.setPassword("short");

        assertThrows(IllegalStateException.class, () -> service.seedDemoUsers());
    }

    @Test
    void seedsExpandedDemoAccountsIdempotently() {
        properties.setEnabled(true);
        properties.setPassword("Demo-Only-Passphrase-2026!");

        when(sysRoleMapper.selectByRoleCode("admin")).thenReturn(role(1L, "admin"));
        when(sysRoleMapper.selectByRoleCode("teacher")).thenReturn(role(2L, "teacher"));
        when(sysRoleMapper.selectByRoleCode("student")).thenReturn(role(3L, "student"));

        Map<String, SysUser> stored = new HashMap<>();
        AtomicLong seq = new AtomicLong(1);
        when(sysUserMapper.selectByNormalizedUsername(any())).thenAnswer(inv -> {
            String key = inv.getArgument(0);
            return stored.get(key.toLowerCase());
        });
        doAnswer(inv -> {
            SysUser user = inv.getArgument(0);
            user.setId(seq.getAndIncrement());
            stored.put(user.getUsername().toLowerCase(), user);
            return 1;
        }).when(sysUserMapper).insert(any(SysUser.class));
        when(sysStudentProfileMapper.insert(any(SysStudentProfile.class))).thenReturn(1);
        when(sysTeacherProfileMapper.insert(any(SysTeacherProfile.class))).thenReturn(1);

        int firstRun = service.seedDemoUsers();
        int secondRun = service.seedDemoUsers();

        assertEquals(45, firstRun);
        assertEquals(0, secondRun);
        assertEquals("DISABLED", stored.get("2023001003").getStatus());
        assertEquals("ENABLED", stored.get("demo_admin").getStatus());
        assertEquals("teacher", stored.get("t10002").getUserType());
        assertEquals("teacher", stored.get("t10004").getUserType());
        assertEquals("ENABLED", stored.get("0020231001").getStatus());
        assertEquals("ENABLED", stored.get("2023001004").getStatus());
        assertEquals("ENABLED", stored.get("2023001101").getStatus());
        assertEquals("ENABLED", stored.get("0020231101").getStatus());
        assertEquals("DISABLED", stored.get("2023001198").getStatus());
        assertEquals(40, DemoDataAccounts.STUDENTS.size());
    }

    @Test
    void leavesRealAccountWithSameUsernameUntouched() {
        properties.setEnabled(true);
        properties.setPassword("Demo-Only-Passphrase-2026!");

        when(sysRoleMapper.selectByRoleCode("admin")).thenReturn(role(1L, "admin"));
        when(sysRoleMapper.selectByRoleCode("teacher")).thenReturn(role(2L, "teacher"));
        when(sysRoleMapper.selectByRoleCode("student")).thenReturn(role(3L, "student"));

        SysUser realAccount = new SysUser();
        realAccount.setId(999L);
        realAccount.setUsername("2023001101");
        realAccount.setRealName("真实同号学生");
        realAccount.setUserType("student");
        realAccount.setStatus("DISABLED");
        realAccount.setCreator("registrar");
        Map<String, SysUser> stored = new HashMap<>();
        stored.put("2023001101", realAccount);
        AtomicLong seq = new AtomicLong(1);
        when(sysUserMapper.selectByNormalizedUsername(any())).thenAnswer(inv -> {
            String key = inv.getArgument(0);
            return stored.get(key.toLowerCase());
        });
        doAnswer(inv -> {
            SysUser user = inv.getArgument(0);
            user.setId(seq.getAndIncrement());
            stored.put(user.getUsername().toLowerCase(), user);
            return 1;
        }).when(sysUserMapper).insert(any(SysUser.class));
        when(sysStudentProfileMapper.insert(any(SysStudentProfile.class))).thenReturn(1);
        when(sysTeacherProfileMapper.insert(any(SysTeacherProfile.class))).thenReturn(1);

        int created = service.seedDemoUsers();

        assertEquals(44, created);
        SysUser preserved = stored.get("2023001101");
        assertEquals(999L, preserved.getId());
        assertEquals("真实同号学生", preserved.getRealName());
        assertEquals("DISABLED", preserved.getStatus());
        assertEquals("registrar", preserved.getCreator());
    }

    private SysRole role(Long id, String code) {
        SysRole role = new SysRole();
        role.setId(id);
        role.setRoleCode(code);
        return role;
    }
}
