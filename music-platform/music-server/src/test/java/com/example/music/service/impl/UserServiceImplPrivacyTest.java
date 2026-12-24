package com.example.music.service.impl;

import com.example.music.common.exception.BusinessException;
import com.example.music.dto.ProfileUpdateDTO;
import com.example.music.entity.User;
import com.example.music.entity.UserProfileVisibility;
import com.example.music.mapper.UserFollowMapper;
import com.example.music.mapper.UserMapper;
import com.example.music.mapper.UserProfileVisibilityMapper;
import com.example.music.security.JwtUtil;
import com.example.music.service.FileStorageService;
import com.example.music.vo.UserVO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class UserServiceImplPrivacyTest {

    @Mock
    private StringRedisTemplate redis;
    @Mock
    private UserMapper userMapper;
    @Mock
    private UserFollowMapper userFollowMapper;
    @Mock
    private UserProfileVisibilityMapper visibilityMapper;
    @Mock
    private JwtUtil jwtUtil;
    @Mock
    private PasswordEncoder passwordEncoder;
    @Mock
    private FileStorageService fileStorageService;
    @InjectMocks
    private UserServiceImpl service;

    private User user(long id, int role) {
        User u = new User();
        u.setId(id);
        u.setUsername("user" + id);
        u.setNickname("用户" + id);
        u.setRole(role);
        u.setStatus(1);
        u.setGender(2);
        u.setBirthday(LocalDate.of(2001, 9, 15));
        u.setRegion("湖北省 孝感市");
        u.setSignature("个人介绍");
        return u;
    }

    private UserProfileVisibility vis(String field, int visibility) {
        UserProfileVisibility row = new UserProfileVisibility();
        row.setFieldCode(field);
        row.setVisibility(visibility);
        return row;
    }

    @Test
    void publicProfileHidesFieldsThatOwnerSetToPrivate() {
        User target = user(133L, 0);
        when(userMapper.selectById(133L)).thenReturn(target);
        when(userFollowMapper.selectCount(any())).thenReturn(0L);
        when(visibilityMapper.selectByUserId(133L)).thenReturn(List.of(
                vis("gender", 0), vis("birthday", 1), vis("region", 0), vis("signature", 0)));

        UserVO result = service.getPublicProfile(133L, 999L);

        assertNull(result.getGender());
        assertEquals(LocalDate.of(2001, 9, 15), result.getBirthday());
        assertNull(result.getRegion());
        assertNull(result.getSignature());
        assertNull(result.getGenderVisible());
        assertNull(result.getBirthdayVisible());
        assertNull(result.getRegionVisible());
        assertNull(result.getSignatureVisible());
    }

    @Test
    void publicProfileDefaultsBirthdayPrivateWhenNoVisibilityRows() {
        User target = user(89L, 0);
        when(userMapper.selectById(89L)).thenReturn(target);
        when(userFollowMapper.selectCount(any())).thenReturn(0L);
        when(visibilityMapper.selectByUserId(89L)).thenReturn(List.of());

        UserVO result = service.getPublicProfile(89L, 133L);

        assertEquals(2, result.getGender());
        assertNull(result.getBirthday(), "生日默认仅自己可见");
        assertEquals("湖北省 孝感市", result.getRegion());
        assertEquals("个人介绍", result.getSignature());
        assertNull(result.getGenderVisible());
    }

    @Test
    void ownerGetsFullProfileAndVisibilityFlags() {
        User target = user(133L, 0);
        when(userMapper.selectById(133L)).thenReturn(target);
        when(userFollowMapper.selectCount(any())).thenReturn(0L);
        when(visibilityMapper.selectByUserId(133L)).thenReturn(List.of());

        UserVO result = service.getPublicProfile(133L, 133L);

        assertEquals(2, result.getGender());
        assertEquals(LocalDate.of(2001, 9, 15), result.getBirthday());
        assertTrue(result.getGenderVisible());
        assertFalse(result.getBirthdayVisible());
        assertTrue(result.getRegionVisible());
        assertTrue(result.getSignatureVisible());
    }

    @Test
    void adminCannotHavePublicProfile() {
        when(userMapper.selectById(1L)).thenReturn(user(1L, 1));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.getPublicProfile(1L, 133L));

        assertEquals(404, ex.getCode());
        assertEquals("用户不存在", ex.getMessage());
    }

    @Test
    void adminCannotUpdateProfile() {
        when(userMapper.selectById(1L)).thenReturn(user(1L, 1));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.updateProfile(1L, new ProfileUpdateDTO()));

        assertEquals(403, ex.getCode());
        verify(userMapper, never()).updateById(any(User.class));
        verifyNoInteractions(visibilityMapper);
    }

    @Test
    void clearBirthdayAndVisibilityUpdateUseExplicitWrites() {
        User target = user(133L, 0);
        when(userMapper.selectById(133L)).thenReturn(target);
        when(visibilityMapper.selectByUserId(133L)).thenReturn(List.of());

        ProfileUpdateDTO dto = new ProfileUpdateDTO();
        dto.setClearBirthday(true);
        dto.setGenderVisible(false);

        UserVO result = service.updateProfile(133L, dto);

        assertNotNull(result);
        verify(userMapper).clearBirthday(133L);
        verify(visibilityMapper).upsert(133L, "gender", 0);
        verify(userMapper, never()).updateById(any(User.class));
    }
}
