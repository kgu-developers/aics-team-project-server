package kgu.developers.domain.permission.domain;

public record AccessContext(String userId, Long sectionId, Long formId) {
    public static AccessContext ofSection(String userId, Long sectionId) {
        return new AccessContext(userId, sectionId, null);
    }

    public static AccessContext ofForm(String userId, Long sectionId, Long formId) {
        return new AccessContext(userId, sectionId, formId);
    }
}