package com.trego.service;

import com.trego.model.User;
import com.trego.model.UserProfile;
import com.trego.repository.NutritionEntryRepository;
import com.trego.repository.UserProfileRepository;
import com.trego.repository.UserRepository;
import com.trego.repository.WorkoutSessionRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AICoachServiceTest {

    @Mock UserRepository userRepository;
    @Mock UserProfileRepository userProfileRepository;
    @Mock WorkoutSessionRepository workoutSessionRepository;
    @Mock NutritionEntryRepository nutritionEntryRepository;
    @Mock OpenAIService openAIService;
    @Mock PremiumAccessService premiumAccessService;
    @InjectMocks AICoachService service;

    @Test
    void chatAnswersFromAnEmptyProfileWhenTheUserHasNone() throws Exception {
        User user = new User("alice");
        when(userRepository.findById("alice")).thenReturn(Optional.of(user));
        when(premiumAccessService.hasPremium(user)).thenReturn(true);
        when(userProfileRepository.findByUserId("alice")).thenReturn(Optional.empty());
        when(workoutSessionRepository.findByUserId("alice")).thenReturn(List.of());
        when(nutritionEntryRepository.findByUserId("alice")).thenReturn(List.of());
        when(openAIService.generateCoachResponse(any(), eq("hi"), anyMap())).thenReturn("Hello!");

        assertThat(service.chatWithAICoach("alice", "hi")).isEqualTo("Hello!");

        ArgumentCaptor<UserProfile> profile = ArgumentCaptor.forClass(UserProfile.class);
        verify(openAIService).generateCoachResponse(profile.capture(), eq("hi"), anyMap());
        assertThat(profile.getValue().getUserId()).isEqualTo("alice");
    }

    @Test
    void chatStillRequiresPremium() throws Exception {
        User user = new User("bob");
        when(userRepository.findById("bob")).thenReturn(Optional.of(user));
        when(premiumAccessService.hasPremium(user)).thenReturn(false);

        assertThatThrownBy(() -> service.chatWithAICoach("bob", "hi"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("premium");
    }
}
