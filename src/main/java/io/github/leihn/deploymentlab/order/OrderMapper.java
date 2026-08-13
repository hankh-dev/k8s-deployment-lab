package io.github.leihn.deploymentlab.order;

import org.apache.ibatis.annotations.Mapper;

import java.util.List;

/**
 * 쿼리는 어노테이션이 아니라 src/main/resources/mapper/OrderMapper.xml에 있다.
 * 나중에 실행계획/인덱스 실험을 할 때 XML이 다루기 편하다.
 */
@Mapper
public interface OrderMapper {

	void insert(Order order);

	List<Order> findAll();

	Order findById(Long id);

}
