package kgu.developers.domain.form.domain;

import static kgu.developers.domain.form.domain.FieldDataType.*;

import java.util.Set;
import lombok.Getter;

@Getter
public enum FieldComponentType {
  TEXT_INPUT(STRING),
  TEXTAREA(STRING),
  RICH_TEXT_EDITOR(STRING),
  NUMBER_INPUT(INTEGER, DECIMAL),
  SLIDER(INTEGER, DECIMAL),
  RATING(INTEGER),
  SWITCH(BOOLEAN),
  CHECKBOX(BOOLEAN),
  RADIO_GROUP(SINGLE_CHOICE, BOOLEAN),
  CHECKBOX_GROUP(MULTIPLE_CHOICE),
  SELECT(SINGLE_CHOICE),
  MULTI_SELECT(MULTIPLE_CHOICE),
  DATE_PICKER(DATE),
  TIME_PICKER(TIME),
  DATETIME_PICKER(DATETIME),
  FILE_UPLOAD(FILE),
  MULTI_FILE_UPLOAD(FILE_LIST);

  private final Set<FieldDataType> supportedTypes;

  FieldComponentType(FieldDataType... supportedTypes) {
    this.supportedTypes = Set.of(supportedTypes);
  }

  public boolean supports(FieldDataType dataType) {
    return supportedTypes.contains(dataType);
  }
}
