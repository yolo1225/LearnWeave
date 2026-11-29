package com.example.learnweave.identity;

import com.example.learnweave.common.BusinessException;
import com.example.learnweave.identity.dto.RegisterRequest;
import com.example.learnweave.identity.entity.IdentityUser;
import com.example.learnweave.identity.mapper.IdentitySecurityEventMapper;
import com.example.learnweave.identity.mapper.IdentityUserMapper;
import com.example.learnweave.identity.mapper.LearnerLinkMapper;
import com.example.learnweave.identity.service.impl.AccountServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class AccountServiceImplTest {
    private IdentityUserMapper users;
    private LearnerLinkMapper learners;
    private AccountServiceImpl service;

    @BeforeEach
    void setUp() {
        users = mock(IdentityUserMapper.class);
        learners = mock(LearnerLinkMapper.class);
        service = new AccountServiceImpl(users, learners, mock(IdentitySecurityEventMapper.class),
                new BCryptPasswordEncoder(4));
        when(users.selectCount(any())).thenReturn(0L);
        when(learners.insert(any(), anyString())).thenReturn(1);
        doAnswer(invocation -> {
            IdentityUser user = invocation.getArgument(0);
            user.setId(7L);
            return 1;
        }).when(users).insert(any(IdentityUser.class));
    }

    @Test
    void registrationNormalizesUsernameAndCreatesLearnerLink() {
        var identity = service.register(new RegisterRequest("  Alice_7  ", "password123", "  Alice  "));

        assertThat(identity.username()).isEqualTo("alice_7");
        assertThat(identity.learnerId()).startsWith("learner_");
        verify(learners).insert(eq(7L), startsWith("learner_"));
    }

    @Test
    void registrationRejectsUsernameOutsideTheSpecifiedAsciiRuleBeforeDatabaseAccess() {
        assertThatThrownBy(() -> service.register(new RegisterRequest("bad-name", "password123", "Alice")))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("code", "VALIDATION_ERROR");
        assertThatThrownBy(() -> service.register(new RegisterRequest("a".repeat(33), "password123", "Alice")))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("code", "VALIDATION_ERROR");
        verifyNoInteractions(users, learners);
    }

    @Test
    void registrationRejectsBcryptUtf8ByteOverflowBeforeDatabaseAccess() {
        String password = "中".repeat(25);
        assertThat(password.getBytes(java.nio.charset.StandardCharsets.UTF_8)).hasSize(75);
        assertThatThrownBy(() -> service.register(new RegisterRequest("alice", password, "Alice")))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("code", "VALIDATION_ERROR");
        verifyNoInteractions(users, learners);
    }
}
