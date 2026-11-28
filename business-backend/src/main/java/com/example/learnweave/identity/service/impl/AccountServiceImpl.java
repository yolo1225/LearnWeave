package com.example.learnweave.identity.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.example.learnweave.common.BusinessException;
import com.example.learnweave.identity.config.PasswordConfig;
import com.example.learnweave.identity.dto.IdentityResponse;
import com.example.learnweave.identity.dto.RegisterRequest;
import com.example.learnweave.identity.entity.IdentityUser;
import com.example.learnweave.identity.mapper.IdentityUserMapper;
import com.example.learnweave.identity.mapper.LearnerLinkMapper;
import com.example.learnweave.identity.service.AccountService;
import lombok.Data;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.sql.Wrapper;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Locale;
import java.util.UUID;

@Data
@Service
public class AccountServiceImpl implements AccountService {
    private final IdentityUserMapper identityUserMapper;
    private final LearnerLinkMapper learnerLinkMapper;
    private final PasswordConfig passwordConfig;
    private final PasswordEncoder passwordEncoder;

//    public AccountServiceImpl(IdentityUserMapper identityUserMapper,
//                              LearnerLinkMapper learnerLinkMapper,
//                              PasswordConfig passwordConfig){
//        this.identityUserMapper = identityUserMapper;
//        this.learnerLinkMapper = learnerLinkMapper;
//        this.passwordConfig = passwordConfig;
//    }

    @Override
    @Transactional
    public IdentityResponse register(RegisterRequest request){
        //Locale.ROOT就是 Java 里一个中立、无语言/国家偏好的 Locale，language、country、variant 都是空字符串，它主要用在程序内部处理，比如字符串大小写转换、键名归一化、哈希比较等，避免受操作系统默认语言环境影响。
        String username = request.username().strip().toLowerCase(Locale.ROOT);
        String displayName = request.displayName().strip();
        String password = request.password();

        boolean exists = identityUserMapper.selectCount(Wrappers.<IdentityUser>lambdaQuery().eq(IdentityUser::getUsername,username))>0;
        if(exists){
            throw new BusinessException(HttpStatus.CONFLICT,"USERNAME_TAKEN","用户已存在");

        }
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);//转换为UTC时间存入数据库，页面展示时再转换为用户所在时区
        IdentityUser user = new IdentityUser();
        user.setPublicId("user_"+ UUID.randomUUID().toString().replace("-",""));
        user.setUsername(username);
        user.setPasswordHash(passwordEncoder.encode(password));
        user.setDisplayName(displayName);
        user.setRole("user");
        user.setStatus("active");
        user.setAuthVersion(0L);
        user.setVersion(0L);
        user.setPasswordChangedAt(now);
        user.setCreatedAt(now);
        user.setUpdatedAt(now);

        try {
            identityUserMapper.insert(user);
        }catch (DuplicateKeyException exception){
            boolean usernameExists = identityUserMapper.selectCount(
                    Wrappers.<IdentityUser>lambdaQuery().eq(IdentityUser::getUsername,username)
            )>0;
            if(usernameExists){
                throw new BusinessException(HttpStatus.CONFLICT,"USERNAME_TAKEN","用户名已存在");

            }
            throw exception;
        }
        String leanerId = "leaner_" + UUID.randomUUID().toString().replace("-","");
        learnerLinkMapper.insert(user.getId(), leanerId);
        return new IdentityResponse(user.getPublicId(),user.getUsername(),user.getDisplayName(),user.getRole(),user.getStatus(),leanerId);

    }
    private void validate(String username,String displayName,String password){
        if(!username.matches("[a-z0-9_]{3,32}")){
            throw invalid("用户名需要为3~32位字母、数字或者下划线");
        }
        if(displayName.isBlank() || displayName.length() > 128 || displayName.codePoints().anyMatch(Character::isISOControl)){
            throw invalid("显示名不能为空或包含控制字符");
        }
        if(password.length()<8 || password.getBytes(StandardCharsets.UTF_8).length > 72){
            throw invalid("密码至少8个字符，UTF-8编码不得超过72字节");
        }
    }

    private BusinessException invalid(String message){
        return new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY,"VALIDATION",message);
    }
}
