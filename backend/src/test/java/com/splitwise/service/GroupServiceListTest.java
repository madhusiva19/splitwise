package com.splitwise.service;

import com.splitwise.dto.ExpenseDtos.BalanceResponse;
import com.splitwise.dto.GroupDtos.GroupSummaryResponse;
import com.splitwise.entity.Currency;
import com.splitwise.entity.Group;
import com.splitwise.entity.GroupMember;
import com.splitwise.entity.GroupType;
import com.splitwise.entity.User;
import com.splitwise.repository.GroupMemberRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class GroupServiceListTest {

    @Mock private GroupMemberRepository groupMemberRepository;
    @Mock private ExpenseService expenseService;
    @InjectMocks private GroupService groupService;

    private final User me = User.builder().id("u1").name("Madhu").email("m@x.com").build();
    private final User anna = User.builder().id("u2").name("Anna").email("a@x.com").build();

    private Group group(String id) {
        return Group.builder().id(id).name("Flat " + id).createdBy(me)
                .currency(Currency.LKR).groupType(GroupType.HOUSEHOLD).build();
    }

    @Test
    void eachGroupCarriesTheCallersOwnBalanceAndTheMemberNames() {
        Group g = group("g1");
        GroupMember mine = GroupMember.builder().group(g).user(me).build();
        GroupMember hers = GroupMember.builder().group(g).user(anna).build();
        when(groupMemberRepository.findByUserId("u1")).thenReturn(List.of(mine));
        when(groupMemberRepository.findByGroupId("g1")).thenReturn(List.of(mine, hers));
        when(expenseService.getGroupBalances("g1")).thenReturn(List.of(
                new BalanceResponse("u1", "Madhu", new BigDecimal("96.67")),
                new BalanceResponse("u2", "Anna", new BigDecimal("-96.67"))));

        GroupSummaryResponse s = groupService.listMyGroups("u1").get(0);

        assertThat(s.yourBalance()).isEqualByComparingTo("96.67");
        assertThat(s.memberNames()).containsExactly("Madhu", "Anna");
        assertThat(s.memberCount()).isEqualTo(2);
    }

    @Test
    void aNegativeBalanceMeansTheCallerOwes() {
        Group g = group("g2");
        GroupMember mine = GroupMember.builder().group(g).user(me).build();
        when(groupMemberRepository.findByUserId("u1")).thenReturn(List.of(mine));
        when(groupMemberRepository.findByGroupId("g2")).thenReturn(List.of(mine));
        when(expenseService.getGroupBalances("g2")).thenReturn(List.of(
                new BalanceResponse("u1", "Madhu", new BigDecimal("-250.00"))));

        assertThat(groupService.listMyGroups("u1").get(0).yourBalance()).isEqualByComparingTo("-250.00");
    }

    @Test
    void aGroupWithNoBalanceRowIsSettled() {
        Group g = group("g3");
        GroupMember mine = GroupMember.builder().group(g).user(me).build();
        when(groupMemberRepository.findByUserId("u1")).thenReturn(List.of(mine));
        when(groupMemberRepository.findByGroupId("g3")).thenReturn(List.of(mine));
        when(expenseService.getGroupBalances("g3")).thenReturn(List.of());

        assertThat(groupService.listMyGroups("u1").get(0).yourBalance()).isEqualByComparingTo("0");
    }
}
