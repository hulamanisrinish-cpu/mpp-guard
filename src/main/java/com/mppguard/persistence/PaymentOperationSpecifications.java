package com.mppguard.persistence;

import com.mppguard.application.OperationFilter;
import com.mppguard.persistence.entity.PaymentOperationEntity;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.jpa.domain.Specification;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Typed filters for the operation listing endpoint.
 *
 * <p>Specifications rather than a single optional-parameter JPQL string: every
 * predicate carries an explicit Java type, so no parameter can arrive at
 * PostgreSQL with an undetermined type. Values are always bound, never
 * interpolated, so a search term cannot become SQL.
 */
public final class PaymentOperationSpecifications {

    private PaymentOperationSpecifications() {
    }

    public static Specification<PaymentOperationEntity> matching(OperationFilter filter) {
        return (root, query, criteriaBuilder) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (filter.status() != null) {
                predicates.add(criteriaBuilder.equal(root.get("status"), filter.status()));
            }
            if (filter.protocol() != null && !filter.protocol().isBlank()) {
                predicates.add(criteriaBuilder.equal(root.get("protocol"), filter.protocol().strip()));
            }
            if (filter.query() != null && !filter.query().isBlank()) {
                String pattern = "%" + filter.query().strip().toLowerCase(Locale.ROOT) + "%";
                predicates.add(criteriaBuilder.or(
                        criteriaBuilder.like(criteriaBuilder.lower(root.get("operationReference")), pattern),
                        criteriaBuilder.like(criteriaBuilder.lower(root.get("providerReference")), pattern)));
            }
            if (filter.createdFrom() != null) {
                predicates.add(criteriaBuilder.greaterThanOrEqualTo(root.get("createdAt"), filter.createdFrom()));
            }
            if (filter.createdTo() != null) {
                predicates.add(criteriaBuilder.lessThanOrEqualTo(root.get("createdAt"), filter.createdTo()));
            }
            return criteriaBuilder.and(predicates.toArray(Predicate[]::new));
        };
    }
}
