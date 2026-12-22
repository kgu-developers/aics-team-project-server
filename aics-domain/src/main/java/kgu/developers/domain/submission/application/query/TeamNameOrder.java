package kgu.developers.domain.submission.application.query;

import java.util.Comparator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import kgu.developers.domain.team.domain.Team;

// 팀명을 문자열로만 세우면 "1팀, 10팀, 2팀"이 된다. 앞자리 숫자를 먼저 보고, 없으면 뒤로 민다.
// 산출물 요약과 내보내기가 같은 순서로 팀을 보여주도록 한 곳에 둔다.
public final class TeamNameOrder {
    private static final Pattern LEADING_NUMBER = Pattern.compile("^(\\d{1,9})");

    public static final Comparator<Team> BY_NAME =
            Comparator.comparingInt((Team team) -> leadingNumber(team.getName()))
                    .thenComparing(Team::getName, Comparator.nullsLast(Comparator.naturalOrder()));

    private TeamNameOrder() {
    }

    private static int leadingNumber(String teamName) {
        if (teamName == null) {
            return Integer.MAX_VALUE;
        }
        Matcher matcher = LEADING_NUMBER.matcher(teamName);
        return matcher.find() ? Integer.parseInt(matcher.group(1)) : Integer.MAX_VALUE;
    }
}
