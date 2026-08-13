package io.github.leihn.deploymentlab.notification;

import io.github.leihn.deploymentlab.order.OrderCreatedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/**
 * order 모듈의 이벤트를 구독한다.
 * <p>
 * {@link ApplicationModuleListener}는 @Async + @Transactional(propagation = REQUIRES_NEW) +
 * @TransactionalEventListener의 조합이다. 즉 이 리스너의 처리 이력이 Modulith 이벤트 발행
 * 레지스트리 테이블에 남고, 처리에 실패하면 미완료 상태로 보존된다.
 */
@Component
class OrderNotificationListener {

	private static final Logger log = LoggerFactory.getLogger(OrderNotificationListener.class);

	@ApplicationModuleListener
	void on(OrderCreatedEvent event) {
		log.info("알림 발송: orderId={}, to={}, product={}, amount={}", event.orderId(), event.customerName(),
				event.product(), event.amount());
	}

}
