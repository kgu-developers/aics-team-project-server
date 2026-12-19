package evaluation.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;

import java.math.BigDecimal;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import kgu.developers.domain.evaluation.domain.Grade;
import kgu.developers.domain.evaluation.infrastructure.GradeJpaEntity;
import kgu.developers.domain.evaluation.infrastructure.GradeRepositoryImpl;
import kgu.developers.domain.evaluation.infrastructure.JpaGradeRepository;

@ExtendWith(MockitoExtension.class)
class GradeExportRepositoryTest {

    @Mock JpaGradeRepository jpaRepository;

    @Test
    void 분반의_삭제되지_않은_성적을_조회한다() {
        Grade grade = Grade.restore(1L, 7L, 10L, "202600001", BigDecimal.TEN,
                BigDecimal.ONE, BigDecimal.TEN, BigDecimal.ZERO, "{}", null, null, null);
        given(jpaRepository.findAllBySectionIdAndDeletedAtIsNull(7L))
                .willReturn(List.of(GradeJpaEntity.toEntity(grade)));

        List<Grade> result = new GradeRepositoryImpl(jpaRepository).findAllBySectionId(7L);

        assertThat(result).extracting(Grade::getUserId).containsExactly("202600001");
    }
}
