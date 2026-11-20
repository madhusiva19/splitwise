package com.splitwise.repository;

import com.splitwise.entity.EmailVerificationCode;
import com.splitwise.entity.VerificationPurpose;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface EmailVerificationCodeRepository extends JpaRepository<EmailVerificationCode, String> {

    // Row lock while checking a code, so parallel guesses can't each see the same attempt count.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from EmailVerificationCode c where c.user.id = :userId and c.purpose = :purpose")
    Optional<EmailVerificationCode> findForUpdate(@Param("userId") String userId,
                                                  @Param("purpose") VerificationPurpose purpose);
}
