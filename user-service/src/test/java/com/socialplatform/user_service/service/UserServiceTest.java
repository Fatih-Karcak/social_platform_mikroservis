package com.socialplatform.user_service.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class UserServiceTest {

    @Test
    void escapesLikeWildcards() {
        assertThat(UserService.escapeLike("a_b%c\\")).isEqualTo("a\\_b\\%c\\\\");
    }
}
