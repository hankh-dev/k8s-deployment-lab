package io.github.leihn.deploymentlab.order;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.List;

@RestController
@RequestMapping("/orders")
class OrderController {

	private final OrderService orderService;

	OrderController(OrderService orderService) {
		this.orderService = orderService;
	}

	@PostMapping
	ResponseEntity<Order> create(@Valid @RequestBody CreateOrderRequest request) {
		Order order = orderService.create(request);
		return ResponseEntity.created(UriComponentsBuilder.fromPath("/orders/{id}").build(order.getId()))
			.body(order);
	}

	@GetMapping
	ResponseEntity<List<Order>> findAll() {
		return ResponseEntity.status(HttpStatus.OK).body(orderService.findAll());
	}

}
