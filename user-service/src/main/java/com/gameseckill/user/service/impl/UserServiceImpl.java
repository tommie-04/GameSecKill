package com.gameseckill.user.service.impl;

import org.springframework.stereotype.Service;
import lombok.extern.slf4j.Slf4j;
import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.lang.UUID;
import cn.hutool.core.util.RandomUtil;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.gameseckill.user.dto.LoginFormDTO;
import com.gameseckill.common.dto.Result;
import com.gameseckill.user.dto.UserDTO;
import com.gameseckill.user.entity.User;
import com.gameseckill.user.mapper.UserMapper;
import com.gameseckill.user.service.IUserService;
import com.gameseckill.user.auth.RegexUtils;
import com.gameseckill.user.auth.UserHolder;
import com.gameseckill.infrastructure.redis.UserSessionStore;
import com.gameseckill.infrastructure.redis.SignInCalendar;
import java.time.LocalDate;

import javax.annotation.Resource;
import javax.servlet.http.HttpSession;

import static com.gameseckill.common.SystemConstants.USER_NICK_NAME_PREFIX;

/**
 * <p>
 * 服务实现类
 * </p>
 *
 * @author 虎哥
 * @since 2021-12-22
 */
@Slf4j
@Service
public class UserServiceImpl extends ServiceImpl<UserMapper, User> implements IUserService {

    @Resource
    private UserSessionStore sessions;
    @Resource
    private SignInCalendar calendar;

    @Override
    public Result sendCode(String phone, HttpSession session) {
        if (RegexUtils.isPhoneInvalid(phone)) {
            return Result.fail("手机号格式错误！");
        }
        String code = RandomUtil.randomNumbers(6);

        sessions.saveCode(phone, code);

        log.debug("发送短信验证码成功，验证码：{}", code);
        return Result.ok();
    }

    @Override
    public Result login(LoginFormDTO loginForm, HttpSession session) {
        String phone = loginForm.getPhone();
        if (RegexUtils.isPhoneInvalid(phone)) {
            return Result.fail("手机号格式错误！");
        }
        String cacheCode = sessions.readCode(phone);
        String code = loginForm.getCode();
        if (cacheCode == null || !cacheCode.equals(code)) {
            return Result.fail("验证码错误");
        }

        User user = query().eq("phone", phone).one();

        if (user == null) {
            user = createUserWithPhone(phone);
        }

        return issueSession(user);
    }

    @Override
    public Result guest() {
        User user = new User();
        user.setNickName("游客_" + RandomUtil.randomString(10));
        save(user);
        return issueSession(user);
    }

    private Result issueSession(User user) {
        String token = UUID.randomUUID().toString(true);
        UserDTO userDTO = BeanUtil.copyProperties(user, UserDTO.class);
        sessions.saveSession(token, userDTO);
        return Result.ok(token);
    }

    @Override
    public Result sign() {
        calendar.mark(UserHolder.getUser().getId(), LocalDate.now());
        return Result.ok();
    }

    @Override
    public Result signCount() {
        return Result.ok(calendar.streak(UserHolder.getUser().getId(), LocalDate.now()));
    }

    private User createUserWithPhone(String phone) {
        User user = new User();
        user.setPhone(phone);
        user.setNickName(USER_NICK_NAME_PREFIX + RandomUtil.randomString(10));
        save(user);
        return user;
    }
}
