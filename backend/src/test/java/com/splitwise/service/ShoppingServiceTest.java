package com.splitwise.service;

import com.splitwise.dto.ShoppingDtos.AddShoppingItemRequest;
import com.splitwise.dto.ShoppingDtos.AssignShoppingItemRequest;
import com.splitwise.dto.ShoppingDtos.ShoppingItemResponse;
import com.splitwise.entity.Group;
import com.splitwise.entity.GroupMember;
import com.splitwise.entity.GroupType;
import com.splitwise.entity.NotificationType;
import com.splitwise.entity.ShoppingItem;
import com.splitwise.entity.User;
import com.splitwise.exception.BadRequestException;
import com.splitwise.exception.ForbiddenException;
import com.splitwise.exception.ResourceNotFoundException;
import com.splitwise.repository.GroupMemberRepository;
import com.splitwise.repository.GroupRepository;
import com.splitwise.repository.ShoppingItemRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ShoppingServiceTest {

    @Mock private ShoppingItemRepository itemRepository;
    @Mock private GroupRepository groupRepository;
    @Mock private GroupMemberRepository groupMemberRepository;
    @Mock private NotificationService notificationService;

    private ShoppingService service;
    private User madhu, anna, outsider;
    private Group household;

    @BeforeEach
    void setUp() {
        service = new ShoppingService(itemRepository, groupRepository, groupMemberRepository, notificationService);
        madhu = User.builder().id("u1").name("Madhu").build();
        anna = User.builder().id("u2").name("Anna").build();
        outsider = User.builder().id("u9").name("Zed").build();
        household = Group.builder().id("g1").name("Flat 4").groupType(GroupType.HOUSEHOLD).createdBy(madhu).build();
        when(groupRepository.findById("g1")).thenReturn(Optional.of(household));
        when(groupMemberRepository.findByGroupId("g1")).thenReturn(List.of(
                GroupMember.builder().group(household).user(madhu).build(),
                GroupMember.builder().group(household).user(anna).build()));
        when(itemRepository.save(any(ShoppingItem.class))).thenAnswer(i -> i.getArgument(0));
    }

    private ShoppingItem item() {
        ShoppingItem i = ShoppingItem.builder().id("i1").group(household).name("Milk").addedBy(madhu).build();
        when(itemRepository.findById("i1")).thenReturn(Optional.of(i));
        return i;
    }

    @Test
    void aMemberAddsAnItemAndTheNameIsTidied() {
        ShoppingItemResponse r = service.add("g1", "u1", new AddShoppingItemRequest("  Rice  ", " 2 kg ", null));
        assertThat(r.name()).isEqualTo("Rice");
        assertThat(r.quantity()).isEqualTo("2 kg");
        assertThat(r.bought()).isFalse();
        assertThat(r.assignedToUserId()).isNull();
    }

    @Test
    void anAssignedItemNotifiesTheOtherPersonButNotYourself() {
        service.add("g1", "u1", new AddShoppingItemRequest("Eggs", null, "u2"));
        verify(notificationService).notify(eq("u2"), eq(NotificationType.SHOPPING_ASSIGNED), anyString(), eq("g1"));

        service.add("g1", "u1", new AddShoppingItemRequest("Tea", null, "u1"));
        verify(notificationService, org.mockito.Mockito.times(1))
                .notify(anyString(), eq(NotificationType.SHOPPING_ASSIGNED), anyString(), anyString());
    }

    @Test
    void youCannotAssignToSomeoneOutsideTheGroup() {
        assertThatThrownBy(() -> service.add("g1", "u1", new AddShoppingItemRequest("Eggs", null, "u9")))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void nonMembersAreRefused() {
        assertThatThrownBy(() -> service.list("g1", "u9")).isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> service.add("g1", "u9", new AddShoppingItemRequest("x", null, null)))
                .isInstanceOf(ForbiddenException.class);
    }

    @Test
    void friendsGroupsHaveNoShoppingList() {
        household.setGroupType(GroupType.FRIENDS);
        assertThatThrownBy(() -> service.list("g1", "u1")).isInstanceOf(BadRequestException.class);
    }

    @Test
    void buyingRecordsWhoAndWhen_andReopeningClearsIt() {
        ShoppingItem i = item();
        ShoppingItemResponse bought = service.markBought("g1", "i1", "u2");
        assertThat(bought.bought()).isTrue();
        assertThat(bought.boughtByName()).isEqualTo("Anna");
        assertThat(bought.boughtAt()).isNotNull();

        ShoppingItemResponse reopened = service.reopen("g1", "i1", "u1");
        assertThat(reopened.bought()).isFalse();
        assertThat(reopened.boughtByName()).isNull();
        assertThat(i.getBoughtAt()).isNull();
    }

    @Test
    void reassigningToTheSamePersonDoesNotNotifyAgain() {
        ShoppingItem i = item();
        i.setAssignedTo(anna);
        service.assign("g1", "i1", "u1", new AssignShoppingItemRequest("u2"));
        verify(notificationService, never()).notify(anyString(), any(), anyString(), anyString());

        service.assign("g1", "i1", "u1", new AssignShoppingItemRequest(null));
        assertThat(i.getAssignedTo()).isNull();
    }

    @Test
    void anItemFromAnotherGroupLooksMissing() {
        Group other = Group.builder().id("g2").name("Other").groupType(GroupType.TRAVEL).createdBy(madhu).build();
        when(itemRepository.findById("x")).thenReturn(Optional.of(
                ShoppingItem.builder().id("x").group(other).name("Bread").addedBy(madhu).build()));
        assertThatThrownBy(() -> service.delete("g1", "x", "u1")).isInstanceOf(ResourceNotFoundException.class);
        verify(itemRepository, never()).delete(any(ShoppingItem.class));
    }
}
