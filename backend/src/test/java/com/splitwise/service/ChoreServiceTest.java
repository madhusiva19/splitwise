package com.splitwise.service;

import com.splitwise.dto.ChoreDtos.AssignChoreRequest;
import com.splitwise.dto.ChoreDtos.ChoreResponse;
import com.splitwise.dto.ChoreDtos.CreateChoreRequest;
import com.splitwise.entity.Chore;
import com.splitwise.entity.ChoreCompletion;
import com.splitwise.entity.ChoreRepeat;
import com.splitwise.entity.Group;
import com.splitwise.entity.GroupMember;
import com.splitwise.entity.GroupType;
import com.splitwise.entity.NotificationType;
import com.splitwise.entity.User;
import com.splitwise.exception.BadRequestException;
import com.splitwise.exception.ForbiddenException;
import com.splitwise.exception.ResourceNotFoundException;
import com.splitwise.repository.ChoreCompletionRepository;
import com.splitwise.repository.ChoreRepository;
import com.splitwise.repository.GroupMemberRepository;
import com.splitwise.repository.GroupRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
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
class ChoreServiceTest {

    // Friday 2026-12-11
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 11);

    @Mock private ChoreRepository choreRepository;
    @Mock private ChoreCompletionRepository completionRepository;
    @Mock private GroupRepository groupRepository;
    @Mock private GroupMemberRepository groupMemberRepository;
    @Mock private NotificationService notificationService;

    private ChoreService service;
    private User madhu, anna, push;
    private Group flat;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(TODAY.atTime(12, 0).toInstant(ZoneOffset.UTC), ZoneOffset.UTC);
        service = new ChoreService(choreRepository, completionRepository, groupRepository,
                groupMemberRepository, notificationService, clock);
        madhu = User.builder().id("u1").name("Madhu").build();
        anna = User.builder().id("u2").name("Anna").build();
        push = User.builder().id("u3").name("Push").build();
        flat = Group.builder().id("g1").name("Flat 4").groupType(GroupType.HOUSEHOLD).createdBy(madhu).build();
        when(groupRepository.findById("g1")).thenReturn(Optional.of(flat));
        when(groupMemberRepository.findByGroupId("g1")).thenReturn(List.of(
                member(madhu, 1), member(anna, 2), member(push, 3)));
        when(choreRepository.save(any(Chore.class))).thenAnswer(i -> i.getArgument(0));
        when(completionRepository.save(any(ChoreCompletion.class))).thenAnswer(i -> i.getArgument(0));
    }

    private GroupMember member(User u, int order) {
        GroupMember m = GroupMember.builder().group(flat).user(u).build();
        m.setJoinedAt(Instant.parse("2026-01-01T00:00:00Z").plusSeconds(order));
        return m;
    }

    private Chore chore(ChoreRepeat repeat, boolean rotate, User assignee, LocalDate due) {
        Chore c = Chore.builder().id("c1").group(flat).title("Kitchen").repeat(repeat).rotate(rotate)
                .assignedTo(assignee).dueDate(due).createdBy(madhu).build();
        when(choreRepository.findById("c1")).thenReturn(Optional.of(c));
        return c;
    }

    @Test
    void createTidiesTheTitleAndNotifiesTheOtherPerson() {
        ChoreResponse r = service.create("g1", "u1",
                new CreateChoreRequest("  Bins  ", "u2", TODAY.plusDays(2), null, null));
        assertThat(r.title()).isEqualTo("Bins");
        assertThat(r.repeat()).isEqualTo(ChoreRepeat.NONE);
        assertThat(r.dueDate()).isEqualTo(TODAY.plusDays(2));
        verify(notificationService).notify(eq("u2"), eq(NotificationType.CHORE_ASSIGNED), anyString(), eq("g1"));
    }

    @Test
    void aRepeatingChoreWithNoDateStartsToday_andRotationNeedsAStartingPerson() {
        assertThat(service.create("g1", "u1", new CreateChoreRequest("Dishes", "u1", null, ChoreRepeat.DAILY, false))
                .dueDate()).isEqualTo(TODAY);
        assertThatThrownBy(() -> service.create("g1", "u1",
                new CreateChoreRequest("Dishes", null, null, ChoreRepeat.DAILY, true)))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void rotateIsIgnoredForAOneOffChore() {
        assertThat(service.create("g1", "u1", new CreateChoreRequest("Fix tap", "u2", null, ChoreRepeat.NONE, true))
                .rotate()).isFalse();
    }

    @Test
    void doingAOneOffChoreFinishesItAndRecordsWho() {
        Chore c = chore(ChoreRepeat.NONE, false, anna, TODAY);
        ChoreResponse r = service.markDone("g1", "c1", "u2");
        assertThat(r.done()).isTrue();
        assertThat(r.lastCompletedByName()).isEqualTo("Anna");
        assertThat(c.isDone()).isTrue();
    }

    @Test
    void aDailyChoreMovesToTomorrowWhenDoneOnTime() {
        Chore c = chore(ChoreRepeat.DAILY, false, anna, TODAY);
        service.markDone("g1", "c1", "u2");
        assertThat(c.isDone()).isFalse();
        assertThat(c.getDueDate()).isEqualTo(TODAY.plusDays(1));
    }

    @Test
    void aChoreDoneLateDoesNotPileUpOrComeDueAgainToday() {
        Chore daily = chore(ChoreRepeat.DAILY, false, anna, TODAY.minusDays(5));
        service.markDone("g1", "c1", "u2");
        assertThat(daily.getDueDate()).isEqualTo(TODAY.plusDays(1));

        Chore weekly = chore(ChoreRepeat.WEEKLY, false, anna, TODAY.minusDays(10));
        service.markDone("g1", "c1", "u2");
        assertThat(weekly.getDueDate()).isAfter(TODAY).isBeforeOrEqualTo(TODAY.plusDays(7));
    }

    @Test
    void doneEarlyKeepsTheScheduleRatherThanSlidingIt() {
        Chore weekly = chore(ChoreRepeat.WEEKLY, false, anna, TODAY.plusDays(3));
        service.markDone("g1", "c1", "u2");
        assertThat(weekly.getDueDate()).isEqualTo(TODAY.plusDays(10));
    }

    @Test
    void aRotatingChorePassesToTheNextPersonInJoinOrderAndWrapsRound() {
        Chore c = chore(ChoreRepeat.WEEKLY, true, madhu, TODAY);
        service.markDone("g1", "c1", "u1");
        assertThat(c.getAssignedTo().getId()).isEqualTo("u2");
        verify(notificationService).notify(eq("u2"), eq(NotificationType.CHORE_ASSIGNED), anyString(), eq("g1"));

        c.setAssignedTo(push);
        service.markDone("g1", "c1", "u3");
        assertThat(c.getAssignedTo().getId()).isEqualTo("u1");
    }

    @Test
    void aChoreThatDoesNotRotateKeepsItsPerson() {
        Chore c = chore(ChoreRepeat.WEEKLY, false, madhu, TODAY);
        service.markDone("g1", "c1", "u2");
        assertThat(c.getAssignedTo().getId()).isEqualTo("u1");
    }

    @Test
    void takingTheChoreOffSomeoneSwitchesRotationOff() {
        Chore c = chore(ChoreRepeat.WEEKLY, true, madhu, TODAY);
        service.assign("g1", "c1", "u1", new AssignChoreRequest(null));
        assertThat(c.getAssignedTo()).isNull();
        assertThat(c.isRotate()).isFalse();
    }

    @Test
    void reopenPutsAFinishedChoreBack() {
        Chore c = chore(ChoreRepeat.NONE, false, anna, TODAY);
        c.setDone(true);
        assertThat(service.reopen("g1", "c1", "u1").done()).isFalse();
    }

    @Test
    void onlyHouseholdMembersCanUseChores() {
        assertThatThrownBy(() -> service.list("g1", "u9")).isInstanceOf(ForbiddenException.class);
        flat.setGroupType(GroupType.FRIENDS);
        assertThatThrownBy(() -> service.list("g1", "u1")).isInstanceOf(BadRequestException.class);
        flat.setGroupType(GroupType.TRAVEL);
        assertThatThrownBy(() -> service.list("g1", "u1")).isInstanceOf(BadRequestException.class);
    }

    @Test
    void aChoreFromAnotherGroupLooksMissing() {
        Group other = Group.builder().id("g2").name("Other").groupType(GroupType.HOUSEHOLD).createdBy(madhu).build();
        when(choreRepository.findById("x")).thenReturn(Optional.of(
                Chore.builder().id("x").group(other).title("t").createdBy(madhu).build()));
        assertThatThrownBy(() -> service.delete("g1", "x", "u1")).isInstanceOf(ResourceNotFoundException.class);
        verify(choreRepository, never()).delete(any(Chore.class));
    }
}
