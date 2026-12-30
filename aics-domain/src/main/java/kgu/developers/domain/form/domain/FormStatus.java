package kgu.developers.domain.form.domain;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum FormStatus {
  DRAFT("임시 저장"),
  ACTIVE("활성"),
  ARCHIVED("보관");

  private final String description;
}
