package io.github.leihn.deploymentlab.order;

import java.math.BigDecimal;

/**
 * order 모듈이 발행하고 notification 모듈이 구독하는 이벤트.
 * order 패키지 루트에 있으므로 Modulith 기준으로 다른 모듈에 공개된 API다.
 */
public record OrderCreatedEvent(Long orderId, String customerName, String product, BigDecimal amount) {
}
