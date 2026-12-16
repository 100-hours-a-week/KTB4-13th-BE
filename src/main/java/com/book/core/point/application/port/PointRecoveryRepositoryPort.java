package com.book.core.point.application.port;

import com.book.core.point.domain.PointRecovery;
import com.book.core.point.domain.PointRecoverySettlement;
import com.book.core.point.domain.enums.PointType;
import java.util.List;
import java.util.Optional;

public interface PointRecoveryRepositoryPort {
    Optional<PointRecovery> findBySource(final PointType sourceType, final Long sourceReferenceId);

    List<PointRecovery> findOutstandingByUserId(final Long userId);

    void save(final PointRecovery recovery);

    void saveSettlement(final PointRecoverySettlement settlement);
}
