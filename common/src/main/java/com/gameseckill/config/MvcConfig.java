package com.gameseckill.config;

import com.gameseckill.infrastructure.redis.UserSessionStore;
import com.gameseckill.user.auth.LoginInterceptor;
import com.gameseckill.user.auth.RefreshTokenInterceptor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import javax.annotation.Resource;

@Configuration
public class MvcConfig implements WebMvcConfigurer {
    @Resource
    private UserSessionStore sessions;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new RefreshTokenInterceptor(sessions)).addPathPatterns("/**").order(0);
        registry.addInterceptor(new LoginInterceptor())
                .excludePathPatterns("/skin-campaigns", "/skins", "/skin-campaigns/{campaignId}", "/skins/{skinId}", "/user/code", "/user/login", "/user/guest", "/error")
                .order(1);
    }
}
