package kgu.developers.domain.permission.application.policy;

import kgu.developers.domain.permission.domain.AccessRule;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class BusinessGroupPolicy {
  public AccessRule canReadForm() {
        // TODO: 사업단 조회 권한 확정 후 구현
        return context -> false;
    }

    public AccessRule canEvaluateForm() {
        // TODO: 사업단 평가 권한 확정 후 구현
        return context -> false;
    }
}