package kgu.developers.domain.form.domain;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.HashSet;
import java.util.Set;

final class FormSchemaValidator {
  private FormSchemaValidator() {
  }

  static void validate(JsonNode schema, Long formId, int version) {
    require(schema != null && schema.isObject(), "schema는 JSON 객체여야 합니다.");
    long schemaFormId = positiveLong(schema, "formId");
    require(formId != null && schemaFormId == formId, "schema.formId가 연결된 폼 ID와 다릅니다.");
    require(positiveLong(schema, "version") == version, "schema.version이 버전 번호와 다릅니다.");
    text(schema, "title");
    JsonNode fields = schema.path("fields");
    require(fields.isArray(), "fields는 배열이어야 합니다.");

    Set<Long> ids = new HashSet<>();
    Set<String> keys = new HashSet<>();
    for (JsonNode field : fields) {
      require(field.isObject(), "각 field는 JSON 객체여야 합니다.");
      require(ids.add(positiveLong(field, "id")), "필드 id가 중복되었습니다.");
      require(keys.add(text(field, "key")), "필드 key가 중복되었습니다.");
      text(field, "label");
      FieldDataType dataType = FieldDataType.valueOf(text(field, "dataType"));
      FieldComponentType component = FieldComponentType.valueOf(text(field, "component"));
      require(component.supports(dataType), component + "는 " + dataType + " 타입을 지원하지 않습니다.");
      require(field.path("props").isObject(), "props는 JSON 객체여야 합니다.");
      require(field.path("required").isBoolean(), "required는 boolean이어야 합니다.");
      long order = positiveLong(field, "displayOrder");
      require(order <= Integer.MAX_VALUE, "displayOrder는 int 범위여야 합니다.");
    }
  }

  private static String text(JsonNode object, String key) {
    JsonNode value = object.path(key);
    require(value.isTextual() && !value.textValue().isBlank(), key + "는 비어 있지 않은 문자열이어야 합니다.");
    return value.textValue();
  }

  private static long positiveLong(JsonNode object, String key) {
    JsonNode value = object.path(key);
    require(value.isIntegralNumber() && value.canConvertToLong() && value.longValue() > 0,
        key + "는 양의 정수여야 합니다.");
    return value.longValue();
  }

  private static void require(boolean valid, String message) {
    if (!valid) {
      throw new IllegalArgumentException(message);
    }
  }
}
