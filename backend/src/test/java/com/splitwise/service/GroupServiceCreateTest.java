package com.splitwise.service;

import com.splitwise.dto.GroupDtos.CreateGroupRequest;
import com.splitwise.dto.GroupDtos.GroupResponse;
import com.splitwise.entity.Currency;
import com.splitwise.entity.Group;
import com.splitwise.entity.GroupMember;
import com.splitwise.entity.GroupType;
import com.splitwise.entity.User;
import com.splitwise.repository.GroupMemberRepository;
import com.splitwise.repository.GroupRepository;
import com.splitwise.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class GroupServiceCreateTest {

    @Mock private GroupRepository groupRepository;
    @Mock private GroupMemberRepository groupMemberRepository;
    @Mock private UserRepository userRepository;
    @InjectMocks private GroupService groupService;

    @BeforeEach
    void setUp() {
        User creator = User.builder().id("u1").name("Madhu").email("m@x.com").build();
        when(userRepository.findById("u1")).thenReturn(Optional.of(creator));
        when(groupRepository.save(any(Group.class))).thenAnswer(i -> i.getArgument(0));
        when(groupMemberRepository.save(any(GroupMember.class))).thenAnswer(i -> i.getArgument(0));
    }

    @Test
    void aGroupWithNoTypeIsAFriendsGroup() {
        GroupResponse res = groupService.createGroup("u1", new CreateGroupRequest("Dinner club", null, null));
        assertThat(res.groupType()).isEqualTo(GroupType.FRIENDS);
        assertThat(res.currency()).isEqualTo(Currency.LKR);
    }

    @Test
    void theChosenTypeIsKept() {
        assertThat(groupService.createGroup("u1", new CreateGroupRequest("Flat 4", Currency.LKR, GroupType.HOUSEHOLD))
                .groupType()).isEqualTo(GroupType.HOUSEHOLD);
        assertThat(groupService.createGroup("u1", new CreateGroupRequest("Ella", Currency.USD, GroupType.TRAVEL))
                .groupType()).isEqualTo(GroupType.TRAVEL);
    }
}
