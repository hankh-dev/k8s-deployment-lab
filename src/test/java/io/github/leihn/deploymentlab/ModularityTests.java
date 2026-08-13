package io.github.leihn.deploymentlab;

import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModules;

/**
 * 모듈 경계 검증. DB가 없어도 도는 테스트라 `./gradlew build`가 MySQL 없이 통과한다.
 * <p>
 * 애플리케이션 컨텍스트를 실제로 띄우는 확인은 docker compose로 MySQL을 올린 뒤에 한다.
 */
class ModularityTests {

	@Test
	void verifiesModularStructure() {
		ApplicationModules.of(DeploymentLabApplication.class).verify();
	}

}
