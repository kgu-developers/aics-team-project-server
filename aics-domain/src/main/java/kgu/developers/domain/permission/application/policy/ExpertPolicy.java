package kgu.developers.domain.permission.application.policy;

import kgu.developers.domain.permission.domain.AccessRule;
import org.springframework.stereotype.Component;

@Component
public class ExpertPolicy {
    public AccessRule canReadForm() {
        // TODO: 산업체 전문가 조회 권한 확정 후 구현
        return context -> false;
    }

    public AccessRule canEvaluateForm() {
        // TODO: 산업체 전문가 평가 권한 확정 후 구현
        return context -> false;
    }
}