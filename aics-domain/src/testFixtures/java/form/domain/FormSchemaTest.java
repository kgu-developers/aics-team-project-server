package form.domain;

import static form.domain.FormSchemaFixtures.schema;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.function.Consumer;
import java.util.stream.Stream;
import kgu.developers.domain.form.domain.FieldComponentType;
import kgu.developers.domain.form.domain.FieldDataType;
import kgu.developers.domain.form.domain.Form;
import kgu.developers.domain.form.domain.FormVersion;
import kgu.developers.domain.form.domain.FormVersionStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

class FormSchemaTest {
  private static final Form FORM = Form.builder().id(1L).build();

  @Test
  void acceptsFullDynamicFormAndDecimalSlider() {
    var schema = schema(1L, 1, "캡스톤 프로젝트 등록");
    field(schema, 1).put("dataType", "DECIMAL");
    FormVersion version = FormVersion.create(FORM, 1, schema, FormVersionStatus.DRAFT);
    assertThat(version.getSchema()).isEqualTo(schema);
    assertThat(version.getSchema().path("title").asText()).isEqualTo("캡스톤 프로젝트 등록");
    assertThat(version.getSchema().path("fields").get(0).path("props").path("maxLength").asInt())
        .isEqualTo(100);
  }

  @ParameterizedTest
  @MethodSource("invalidSchemas")
  void rejectsInvalidSchemasOnCreateAndUpdate(Consumer<ObjectNode> invalidate) {
    var valid = schema(1L, 1, "신청서");
    FormVersion version = FormVersion.create(FORM, 1, valid, FormVersionStatus.DRAFT);
    var invalid = valid.deepCopy();
    invalidate.accept(invalid);

    assertThatThrownBy(() -> FormVersion.create(FORM, 1, invalid, FormVersionStatus.DRAFT))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> version.updateSchema(invalid))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(version.getSchema()).isEqualTo(valid);
  }

  static Stream<Consumer<ObjectNode>> invalidSchemas() {
    return Stream.of(
        s -> s.put("formId", 2),
        s -> s.put("version", 2),
        s -> s.put("title", " "),
        s -> s.remove("fields"),
        s -> field(s, 0).put("id", 102),
        s -> field(s, 0).put("key", "projectProgress"),
        s -> field(s, 0).put("label", ""),
        s -> field(s, 0).put("dataType", "NUMBER"),
        s -> field(s, 0).put("component", "INPUT"),
        s -> field(s, 0).put("component", "SLIDER"),
        s -> field(s, 0).put("props", "invalid"),
        s -> field(s, 0).put("required", "true"),
        s -> field(s, 0).put("displayOrder", 1.5),
        s -> field(s, 0).put("id", 0),
        s -> field(s, 0).put("displayOrder", Long.MAX_VALUE)
    );
  }

  @ParameterizedTest
  @EnumSource(value = FormVersionStatus.class, names = "DRAFT", mode = EnumSource.Mode.EXCLUDE)
  void rejectsSchemaUpdateUnlessDraft(FormVersionStatus status) {
    var original = schema(1L, 1, "신청서");
    FormVersion version = FormVersion.create(FORM, 1, original, status);

    assertThatThrownBy(() -> version.updateSchema(schema(1L, 1, "수정본")))
        .isInstanceOf(IllegalStateException.class);
    assertThat(version.getSchema()).isEqualTo(original);
  }

  @Test
  void checksComponentCompatibility() {
    assertThat(FieldComponentType.SLIDER.supports(FieldDataType.INTEGER)).isTrue();
    assertThat(FieldComponentType.SLIDER.supports(FieldDataType.DECIMAL)).isTrue();
    assertThat(FieldComponentType.SLIDER.supports(FieldDataType.STRING)).isFalse();
    assertThat(FieldComponentType.RADIO_GROUP.supports(FieldDataType.BOOLEAN)).isTrue();
    assertThat(FieldComponentType.RADIO_GROUP.supports(FieldDataType.SINGLE_CHOICE)).isTrue();
  }

  private static ObjectNode field(ObjectNode schema, int index) {
    return (ObjectNode) schema.path("fields").get(index);
  }
}
