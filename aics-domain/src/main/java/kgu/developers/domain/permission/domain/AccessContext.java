package kgu.developers.domain.permission.domain;

public record AccessContext(String userId, Long sectionId, Long teamId, Long formId) {
    public static AccessContext ofSection(String userId, Long sectionId) {
        return new AccessContext(userId, sectionId, null, null);
    }

    public static AccessContext ofTeam(String userId, Long sectionId, Long teamId) {
        return new AccessContext(userId, sectionId, teamId, null);
    }

    // 분반과 팀은 요청값이 아니라 저장된 폼의 소유 정보로 지정한다.
    public static AccessContext ofForm(String userId, Long sectionId, Long teamId, Long formId) {
        return new AccessContext(userId, sectionId, teamId, formId);
    }
}
