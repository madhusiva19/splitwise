package com.splitwise.service;

import com.splitwise.entity.Expense;
import com.splitwise.entity.ExpenseReceipt;
import com.splitwise.entity.GroupMember;
import com.splitwise.exception.BadRequestException;
import com.splitwise.exception.ForbiddenException;
import com.splitwise.exception.ResourceNotFoundException;
import com.splitwise.repository.ExpenseReceiptRepository;
import com.splitwise.repository.ExpenseRepository;
import com.splitwise.repository.GroupMemberRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;
import java.util.Set;

// Storage + display only — no OCR/parsing. Any group member can attach or remove a receipt
// (unlike editing the expense itself, which is payer-only): whoever has the physical receipt
// or photo might not be who paid, so gating this to the payer would just mean asking them to
// do it instead.
@Service
@RequiredArgsConstructor
public class ExpenseReceiptService {

    private static final Set<String> ALLOWED_CONTENT_TYPES = Set.of("image/jpeg", "image/png", "image/webp", "image/gif");
    private static final long MAX_SIZE_BYTES = 5L * 1024 * 1024;

    public record ReceiptData(byte[] data, String contentType, String fileName) {}

    private final ExpenseReceiptRepository expenseReceiptRepository;
    private final ExpenseRepository expenseRepository;
    private final GroupMemberRepository groupMemberRepository;

    @Transactional
    public void uploadReceipt(String groupId, String expenseId, String requesterUserId, MultipartFile file) {
        Expense expense = requireExpenseInGroup(groupId, expenseId, requesterUserId);

        if (file.isEmpty()) {
            throw new BadRequestException("No file provided");
        }
        if (file.getSize() > MAX_SIZE_BYTES) {
            throw new BadRequestException("Receipt image must be 5MB or smaller");
        }
        String claimedType = file.getContentType();
        if (claimedType == null || !ALLOWED_CONTENT_TYPES.contains(claimedType)) {
            throw new BadRequestException("Receipt must be a JPEG, PNG, WEBP, or GIF image");
        }

        byte[] data;
        try {
            data = file.getBytes();
        } catch (IOException e) {
            throw new BadRequestException("Failed to read uploaded file");
        }

        // The browser's Content-Type is just a label the uploader chose. Check the file's own
        // signature bytes, and store the type they show, so a non-image (HTML, SVG, a script)
        // can never be saved and later served back as an "image".
        String actualType = detectImageType(data);
        if (actualType == null) {
            throw new BadRequestException("That file isn't a JPEG, PNG, WEBP, or GIF image");
        }

        // Replace any existing receipt (the unique constraint on expense_id means an insert
        // would fail otherwise) — "upload" doubles as "replace" from the caller's perspective.
        ExpenseReceipt receipt = expenseReceiptRepository.findByExpenseId(expenseId)
                .orElseGet(() -> ExpenseReceipt.builder().expense(expense).build());
        receipt.setContentType(actualType);
        receipt.setFileName(safeFileName(file.getOriginalFilename(), actualType));
        receipt.setData(data);
        expenseReceiptRepository.save(receipt);
    }

    @Transactional(readOnly = true)
    public ReceiptData getReceipt(String groupId, String expenseId, String requesterUserId) {
        requireExpenseInGroup(groupId, expenseId, requesterUserId);

        ExpenseReceipt receipt = expenseReceiptRepository.findByExpenseId(expenseId)
                .orElseThrow(() -> new ResourceNotFoundException("This expense has no receipt"));
        return new ReceiptData(receipt.getData(), receipt.getContentType(), receipt.getFileName());
    }

    @Transactional
    public void deleteReceipt(String groupId, String expenseId, String requesterUserId) {
        requireExpenseInGroup(groupId, expenseId, requesterUserId);

        expenseReceiptRepository.findByExpenseId(expenseId)
                .ifPresent(expenseReceiptRepository::delete);
    }

    /** The image type shown by the file's first bytes, or null if it isn't one we accept. */
    static String detectImageType(byte[] d) {
        if (d == null) return null;
        if (startsWith(d, 0, 0xFF, 0xD8, 0xFF)) return "image/jpeg";
        if (startsWith(d, 0, 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A)) return "image/png";
        if (startsWith(d, 0, 'G', 'I', 'F', '8', '7', 'a') || startsWith(d, 0, 'G', 'I', 'F', '8', '9', 'a')) return "image/gif";
        if (startsWith(d, 0, 'R', 'I', 'F', 'F') && startsWith(d, 8, 'W', 'E', 'B', 'P')) return "image/webp";
        return null;
    }

    private static boolean startsWith(byte[] data, int offset, int... expected) {
        if (data.length < offset + expected.length) return false;
        for (int i = 0; i < expected.length; i++) {
            if ((data[offset + i] & 0xFF) != expected[i]) return false;
        }
        return true;
    }

    /**
     * The uploader's file name, reduced to a plain name: no folders, no control or quote
     * characters, at most 100 characters, and an extension that matches the real type.
     */
    static String safeFileName(String original, String contentType) {
        String ext = switch (contentType) {
            case "image/jpeg" -> ".jpg";
            case "image/png" -> ".png";
            case "image/gif" -> ".gif";
            default -> ".webp";
        };
        String name = original == null ? "" : original;
        name = name.substring(Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\')) + 1);
        int dot = name.lastIndexOf('.');
        if (dot > 0) name = name.substring(0, dot);
        // Letters, digits and combining marks (Sinhala and Tamil vowel signs are marks) survive.
        name = name.replaceAll("[^\\p{L}\\p{M}\\p{N} ._-]", "").trim();
        if (name.isEmpty()) name = "receipt";
        if (name.length() > 90) name = name.substring(0, 90);
        return name + ext;
    }

    private Expense requireExpenseInGroup(String groupId, String expenseId, String requesterUserId) {
        Expense expense = expenseRepository.findById(expenseId)
                .orElseThrow(() -> new ResourceNotFoundException("Expense not found"));
        if (expense.getDeletedAt() != null || !expense.getGroup().getId().equals(groupId)) {
            throw new ResourceNotFoundException("Expense not found");
        }
        List<GroupMember> members = groupMemberRepository.findByGroupId(groupId);
        boolean isMember = members.stream().anyMatch(m -> m.getUser().getId().equals(requesterUserId));
        if (!isMember) {
            throw new ForbiddenException("You're not a member of this group");
        }
        return expense;
    }
}
