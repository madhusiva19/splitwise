package com.splitwise.service;

import com.splitwise.entity.Expense;
import com.splitwise.entity.ExpenseCategory;
import com.splitwise.entity.ExpenseReceipt;
import com.splitwise.entity.Group;
import com.splitwise.entity.GroupMember;
import com.splitwise.entity.SplitType;
import com.splitwise.entity.User;
import com.splitwise.exception.BadRequestException;
import com.splitwise.exception.ForbiddenException;
import com.splitwise.exception.ResourceNotFoundException;
import com.splitwise.repository.ExpenseReceiptRepository;
import com.splitwise.repository.ExpenseRepository;
import com.splitwise.repository.GroupMemberRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.mock.web.MockMultipartFile;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ExpenseReceiptServiceTest {

    @Mock private ExpenseReceiptRepository expenseReceiptRepository;
    @Mock private ExpenseRepository expenseRepository;
    @Mock private GroupMemberRepository groupMemberRepository;

    private ExpenseReceiptService service;

    private static final String GROUP_ID = "group-1";
    private static final String EXPENSE_ID = "exp-1";

    private Expense expense;

    @BeforeEach
    void setUp() {
        service = new ExpenseReceiptService(expenseReceiptRepository, expenseRepository, groupMemberRepository);

        User alice = User.builder().id("alice").name("Alice").build();
        Group group = Group.builder().id(GROUP_ID).name("Trip").createdBy(alice).build();
        expense = Expense.builder()
                .id(EXPENSE_ID).group(group).paidBy(alice).description("Dinner")
                .amount(new BigDecimal("10.00")).splitType(SplitType.EQUAL).category(ExpenseCategory.FOOD)
                .build();

        when(expenseRepository.findById(EXPENSE_ID)).thenReturn(Optional.of(expense));
        when(groupMemberRepository.findByGroupId(GROUP_ID))
                .thenReturn(List.of(GroupMember.builder().group(group).user(alice).build()));
    }

    @Test
    void uploadReceipt_rejectsNonMember() {
        MockMultipartFile file = new MockMultipartFile("file", "r.png", "image/png", new byte[]{1});
        assertThatThrownBy(() -> service.uploadReceipt(GROUP_ID, EXPENSE_ID, "outsider", file))
                .isInstanceOf(ForbiddenException.class);
    }

    @Test
    void uploadReceipt_rejectsExpenseFromAnotherGroup() {
        expense.setGroup(Group.builder().id("other-group").name("Other").createdBy(expense.getPaidBy()).build());
        MockMultipartFile file = new MockMultipartFile("file", "r.png", "image/png", new byte[]{1});
        assertThatThrownBy(() -> service.uploadReceipt(GROUP_ID, EXPENSE_ID, "alice", file))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void uploadReceipt_rejectsDisallowedContentType() {
        MockMultipartFile file = new MockMultipartFile("file", "r.pdf", "application/pdf", new byte[]{1});
        assertThatThrownBy(() -> service.uploadReceipt(GROUP_ID, EXPENSE_ID, "alice", file))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void uploadReceipt_rejectsOversizedFile() {
        byte[] tooBig = new byte[6 * 1024 * 1024];
        MockMultipartFile file = new MockMultipartFile("file", "r.png", "image/png", tooBig);
        assertThatThrownBy(() -> service.uploadReceipt(GROUP_ID, EXPENSE_ID, "alice", file))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void uploadReceipt_rejectsEmptyFile() {
        MockMultipartFile file = new MockMultipartFile("file", "r.png", "image/png", new byte[0]);
        assertThatThrownBy(() -> service.uploadReceipt(GROUP_ID, EXPENSE_ID, "alice", file))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void uploadReceipt_createsNewReceiptWhenNoneExists() {
        when(expenseReceiptRepository.findByExpenseId(EXPENSE_ID)).thenReturn(Optional.empty());
        byte[] data = png(4);
        MockMultipartFile file = new MockMultipartFile("file", "receipt.png", "image/png", data);

        service.uploadReceipt(GROUP_ID, EXPENSE_ID, "alice", file);

        ArgumentCaptor<ExpenseReceipt> captor = ArgumentCaptor.forClass(ExpenseReceipt.class);
        verify(expenseReceiptRepository).save(captor.capture());
        assertThat(captor.getValue().getContentType()).isEqualTo("image/png");
        assertThat(captor.getValue().getFileName()).isEqualTo("receipt.png");
        assertThat(captor.getValue().getData()).isEqualTo(data);
    }

    @Test
    void uploadReceipt_replacesExistingReceiptInPlace() {
        ExpenseReceipt existing = ExpenseReceipt.builder()
                .id("receipt-1").expense(expense).contentType("image/jpeg").fileName("old.jpg")
                .data(new byte[]{9}).build();
        when(expenseReceiptRepository.findByExpenseId(EXPENSE_ID)).thenReturn(Optional.of(existing));
        byte[] newData = png(3);
        MockMultipartFile file = new MockMultipartFile("file", "new.png", "image/png", newData);

        service.uploadReceipt(GROUP_ID, EXPENSE_ID, "alice", file);

        ArgumentCaptor<ExpenseReceipt> captor = ArgumentCaptor.forClass(ExpenseReceipt.class);
        verify(expenseReceiptRepository).save(captor.capture());
        assertThat(captor.getValue().getId()).isEqualTo("receipt-1"); // same row, not a new one
        assertThat(captor.getValue().getContentType()).isEqualTo("image/png");
        assertThat(captor.getValue().getData()).isEqualTo(newData);
    }

    // ---- the file's real type, not the label it was uploaded with ----

    private static final byte[] PNG_SIGNATURE = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A};

    private static byte[] png(int extraBytes) {
        byte[] d = new byte[PNG_SIGNATURE.length + extraBytes];
        System.arraycopy(PNG_SIGNATURE, 0, d, 0, PNG_SIGNATURE.length);
        return d;
    }

    @Test
    void uploadReceipt_rejectsHtmlDisguisedAsPng() {
        when(expenseReceiptRepository.findByExpenseId(EXPENSE_ID)).thenReturn(Optional.empty());
        byte[] html = "<html><script>alert(1)</script></html>".getBytes();
        MockMultipartFile file = new MockMultipartFile("file", "cute.png", "image/png", html);

        assertThatThrownBy(() -> service.uploadReceipt(GROUP_ID, EXPENSE_ID, "alice", file))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("isn't a JPEG, PNG, WEBP, or GIF");
        org.mockito.Mockito.verify(expenseReceiptRepository, org.mockito.Mockito.never()).save(any());
    }

    @Test
    void uploadReceipt_storesTheDetectedTypeNotTheClaimedOne() {
        when(expenseReceiptRepository.findByExpenseId(EXPENSE_ID)).thenReturn(Optional.empty());
        byte[] jpeg = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 0x10};
        MockMultipartFile file = new MockMultipartFile("file", "photo.png", "image/png", jpeg);

        service.uploadReceipt(GROUP_ID, EXPENSE_ID, "alice", file);

        ArgumentCaptor<ExpenseReceipt> captor = ArgumentCaptor.forClass(ExpenseReceipt.class);
        verify(expenseReceiptRepository).save(captor.capture());
        assertThat(captor.getValue().getContentType()).isEqualTo("image/jpeg");
        assertThat(captor.getValue().getFileName()).isEqualTo("photo.jpg");
    }

    @Test
    void detectImageType_recognisesEachAllowedFormat() {
        assertThat(ExpenseReceiptService.detectImageType(png(0))).isEqualTo("image/png");
        assertThat(ExpenseReceiptService.detectImageType(new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF})).isEqualTo("image/jpeg");
        assertThat(ExpenseReceiptService.detectImageType("GIF89a....".getBytes())).isEqualTo("image/gif");
        assertThat(ExpenseReceiptService.detectImageType("RIFF\0\0\0\0WEBPVP8 ".getBytes())).isEqualTo("image/webp");
        assertThat(ExpenseReceiptService.detectImageType("<svg xmlns=".getBytes())).isNull();
        assertThat(ExpenseReceiptService.detectImageType(new byte[]{(byte) 0x89, 'P'})).isNull();
    }

    @Test
    void safeFileName_stripsPathsAndOddCharacters() {
        assertThat(ExpenseReceiptService.safeFileName("..\\..\\windows\\evil\".png", "image/png")).isEqualTo("evil.png");
        assertThat(ExpenseReceiptService.safeFileName("/tmp/a<b>c.jpeg", "image/jpeg")).isEqualTo("abc.jpg");
        assertThat(ExpenseReceiptService.safeFileName(null, "image/gif")).isEqualTo("receipt.gif");
        assertThat(ExpenseReceiptService.safeFileName("x".repeat(300) + ".png", "image/png")).hasSize(94);
        assertThat(ExpenseReceiptService.safeFileName("බිල්පත.png", "image/png")).isEqualTo("බිල්පත.png");
    }

    @Test
    void getReceipt_throwsWhenNoneExists() {
        when(expenseReceiptRepository.findByExpenseId(EXPENSE_ID)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.getReceipt(GROUP_ID, EXPENSE_ID, "alice"))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void getReceipt_returnsDataWhenPresent() {
        ExpenseReceipt receipt = ExpenseReceipt.builder()
                .id("receipt-1").expense(expense).contentType("image/png").fileName("r.png")
                .data(new byte[]{1, 2}).build();
        when(expenseReceiptRepository.findByExpenseId(EXPENSE_ID)).thenReturn(Optional.of(receipt));

        ExpenseReceiptService.ReceiptData result = service.getReceipt(GROUP_ID, EXPENSE_ID, "alice");

        assertThat(result.contentType()).isEqualTo("image/png");
        assertThat(result.fileName()).isEqualTo("r.png");
        assertThat(result.data()).containsExactly(1, 2);
    }

    @Test
    void deleteReceipt_deletesWhenPresent() {
        ExpenseReceipt receipt = ExpenseReceipt.builder().id("receipt-1").expense(expense).build();
        when(expenseReceiptRepository.findByExpenseId(EXPENSE_ID)).thenReturn(Optional.of(receipt));

        service.deleteReceipt(GROUP_ID, EXPENSE_ID, "alice");

        verify(expenseReceiptRepository).delete(receipt);
    }

    @Test
    void deleteReceipt_isNoOpWhenNoneExists() {
        when(expenseReceiptRepository.findByExpenseId(EXPENSE_ID)).thenReturn(Optional.empty());

        service.deleteReceipt(GROUP_ID, EXPENSE_ID, "alice");

        verify(expenseReceiptRepository, org.mockito.Mockito.never()).delete(any());
    }
}
