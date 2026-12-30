package form.domain;

import com.fasterxml.jackson.databind.node.ObjectNode;
import kgu.developers.common.json.JsonConverter;

final class FormSchemaFixtures {
  private FormSchemaFixtures() {
  }

  static ObjectNode schema(long formId, int version, String title) {
    ObjectNode schema = (ObjectNode) JsonConverter.parse("""
        {
          "fields": [
            {
              "id": 101,
              "key": "projectName",
              "label": "프로젝트 명",
              "dataType": "STRING",
              "component": "TEXT_INPUT",
              "props": {"placeholder": "프로젝트 명을 입력하세요.", "maxLength": 100},
              "required": true,
              "displayOrder": 1
            },
            {
              "id": 102,
              "key": "projectProgress",
              "label": "개발 진행률",
              "dataType": "INTEGER",
              "component": "SLIDER",
              "props": {"min": 0, "max": 100, "step": 5, "unit": "%"},
              "required": true,
              "displayOrder": 2
            }
          ]
        }
        """);
    return schema.put("formId", formId).put("version", version).put("title", title);
  }
}
