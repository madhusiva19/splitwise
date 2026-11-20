package com.splitwise.entity;

import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "table_bill_claims", uniqueConstraints = {
        @UniqueConstraint(columnNames = {"item_id", "user_id"})
})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class TableBillClaim {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private String id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "item_id", nullable = false)
    private TableBillItem item;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;
}
