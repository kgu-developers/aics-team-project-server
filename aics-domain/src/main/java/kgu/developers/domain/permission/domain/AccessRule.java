package kgu.developers.domain.permission.domain;

@FunctionalInterface
public interface AccessRule {
    boolean matches(AccessContext context);

    default AccessRule and(AccessRule other) {
        return context ->
                this.matches(context)
                        && other.matches(context);
    }

    default AccessRule or(AccessRule other) {
        return context ->
                this.matches(context)
                        || other.matches(context);
    }

    default AccessRule not() {
        return context -> !this.matches(context);
    }
}