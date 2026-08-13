package io.github.leihn.deploymentlab.order;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class OrderService {

	private static final Logger log = LoggerFactory.getLogger(OrderService.class);

	private final OrderRegistrar registrar;

	private final OrderMapper orderMapper;

	private final long processingDelayMillis;

	OrderService(OrderRegistrar registrar, OrderMapper orderMapper,
			@Value("${app.order.processing-delay-ms}") long processingDelayMillis) {
		this.registrar = registrar;
		this.orderMapper = orderMapper;
		this.processingDelayMillis = processingDelayMillis;
	}

	/**
	 * 의도적으로 느린 주문 생성. 배포 중 5xx / graceful shutdown 실험에 쓸 "오래 걸리는 요청"이다.
	 * <p>
	 * 지연은 트랜잭션 <em>밖</em>에서 일어난다. 트랜잭션 안에서 자면 그동안 커넥션을 쥐고 있게 되어
	 * 나중에 할 커넥션 풀 실험의 결과가 이 인위적인 지연에 오염된다.
	 */
	public Order create(CreateOrderRequest request) {
		simulateSlowProcessing();
		Order order = registrar.register(request);
		log.info("주문 생성 완료: id={}, customer={}", order.getId(), order.getCustomerName());
		return order;
	}

	@Transactional(readOnly = true)
	public List<Order> findAll() {
		return orderMapper.findAll();
	}

	private void simulateSlowProcessing() {
		if (processingDelayMillis <= 0) {
			return;
		}
		try {
			Thread.sleep(processingDelayMillis);
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException("주문 처리가 중단되었습니다", ex);
		}
	}

}
