package io.github.leihn.deploymentlab.order;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * MyBatis XML 매퍼가 채우는 주문 도메인 타입.
 * record가 아니라 setter를 둔 클래스인 이유는 MyBatis의 기본 리절트 매핑을 그대로 쓰기 위해서다.
 */
public class Order {

	private Long id;
	private String customerName;
	private String product;
	private int quantity;
	private BigDecimal amount;
	private String status;
	private LocalDateTime createdAt;

	public Long getId() {
		return id;
	}

	public void setId(Long id) {
		this.id = id;
	}

	public String getCustomerName() {
		return customerName;
	}

	public void setCustomerName(String customerName) {
		this.customerName = customerName;
	}

	public String getProduct() {
		return product;
	}

	public void setProduct(String product) {
		this.product = product;
	}

	public int getQuantity() {
		return quantity;
	}

	public void setQuantity(int quantity) {
		this.quantity = quantity;
	}

	public BigDecimal getAmount() {
		return amount;
	}

	public void setAmount(BigDecimal amount) {
		this.amount = amount;
	}

	public String getStatus() {
		return status;
	}

	public void setStatus(String status) {
		this.status = status;
	}

	public LocalDateTime getCreatedAt() {
		return createdAt;
	}

	public void setCreatedAt(LocalDateTime createdAt) {
		this.createdAt = createdAt;
	}

}
