package kgu.developers.domain.form.domain;

import static jakarta.persistence.EnumType.STRING;
import static jakarta.persistence.FetchType.LAZY;
import static jakarta.persistence.GenerationType.IDENTITY;
import static lombok.AccessLevel.PROTECTED;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.persistence.*;
import java.time.LocalDateTime;
import kgu.developers.common.json.JsonConverter;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(
    name = "form_version",
    uniqueConstraints = @UniqueConstraint(
        name = "uk_form_version_form_version",
        columnNames = {"form_id", "version"}
    )
)
@Getter
@NoArgsConstructor(access = PROTECTED)
public class FormVersion {
  @Id
  @GeneratedValue(strategy = IDENTITY)
  private Long id;

  @ManyToOne(fetch = LAZY, optional = false)
  @JoinColumn(name = "form_id", nullable = false)
  private Form form;

  @Column(nullable = false)
  private int version;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(columnDefinition = "jsonb", nullable = false)
  private JsonNode schema;

  @Enumerated(STRING)
  @Column(nullable = false, length = 16)
  private FormVersionStatus status;

  @Version
  @Column(name = "lock_version")
  private Long lockVersion;

  @Column(name = "published_at")
  private LocalDateTime publishedAt;

  @Builder
  public FormVersion(Long id, Form form, int version, JsonNode schema,
      FormVersionStatus status, Long lockVersion, LocalDateTime publishedAt) {
    this.id = id;
    this.form = form;
    this.version = version;
    this.schema = schema == null ? null : schema.deepCopy();
    this.status = status;
    this.lockVersion = lockVersion;
    this.publishedAt = publishedAt;
  }

  public static FormVersion create(Form form, int version, JsonNode schema, FormVersionStatus status) {
    FormSchemaValidator.validate(schema, form == null ? null : form.getId(), version);
    return FormVersion.builder()
        .form(form)
        .version(version)
        .schema(schema)
        .status(status)
        .build();
  }

  // 외부에서 JSON을 직접 수정해 updateSchema의 상태 검사를 우회하지 못하도록 복사본을 반환한다.
  public JsonNode getSchema() {
    return schema == null ? null : schema.deepCopy();
  }

  public void updateSchema(JsonNode schema) {
    if (status != FormVersionStatus.DRAFT) {
      throw new IllegalStateException("임시 저장 상태의 버전만 스키마를 수정할 수 있습니다.");
    }
    FormSchemaValidator.validate(schema, form == null ? null : form.getId(), version);
    this.schema = schema.deepCopy();
  }

  @PrePersist
  @PreUpdate
  private void validateSchema() {
    FormSchemaValidator.validate(schema, form == null ? null : form.getId(), version);
    // Hibernate의 JSON 스냅샷과 숫자 노드 타입을 맞춰 불필요한 UPDATE를 방지한다.
    schema = JsonConverter.parse(schema.toString());
  }
}
