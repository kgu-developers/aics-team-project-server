package kgu.developers.domain.form.domain;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum FormVersionStatus {
  DRAFT("임시 저장"),
  PUBLISHED("게시"),
  ARCHIVED("보관");

  private final String description;
}
