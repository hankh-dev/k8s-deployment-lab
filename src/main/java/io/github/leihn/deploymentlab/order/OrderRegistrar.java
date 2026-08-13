package io.github.leihn.deploymentlab.order;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

/**
 * 주문 저장과 이벤트 발행을 한 트랜잭션으로 묶는다.
 * <p>
 * Modulith의 이벤트 발행 레지스트리는 트랜잭션 안에서 발행된 이벤트를 기록하므로,
 * publishEvent는 반드시 트랜잭션 경계 안에서 일어나야 한다.
 */
@Component
class OrderRegistrar {

	private final OrderMapper orderMapper;

	private final ApplicationEventPublisher events;

	OrderRegistrar(OrderMapper orderMapper, ApplicationEventPublisher events) {
		this.orderMapper = orderMapper;
		this.events = events;
	}

	@Transactional
	Order register(CreateOrderRequest request) {
		Order order = new Order();
		order.setCustomerName(request.customerName());
		order.setProduct(request.product());
		order.setQuantity(request.quantity());
		order.setAmount(request.amount());
		order.setStatus("CREATED");
		order.setCreatedAt(LocalDateTime.now());

		orderMapper.insert(order);

		events.publishEvent(new OrderCreatedEvent(order.getId(), order.getCustomerName(), order.getProduct(),
				order.getAmount()));

		return order;
	}

}
