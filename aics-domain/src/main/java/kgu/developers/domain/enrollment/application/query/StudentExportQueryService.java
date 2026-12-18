package kgu.developers.domain.enrollment.application.query;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import kgu.developers.domain.enrollment.domain.EnrollmentRepository;
import kgu.developers.domain.section.domain.SectionRepository;
import kgu.developers.domain.section.exception.SectionNotFoundException;
import kgu.developers.domain.user.domain.User;
import kgu.developers.domain.user.domain.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class StudentExportQueryService {
 private static final int BATCH_SIZE=100;
 private final EnrollmentRepository enrollmentRepository;
 private final SectionRepository sectionRepository;
 private final UserRepository userRepository;
 public List<StudentExportData> getBySectionId(Long sectionId) {
  if(sectionRepository.findById(sectionId).isEmpty()) throw new SectionNotFoundException();
  var enrollments=enrollmentRepository.findAllBySectionId(sectionId).stream()
      .sorted(Comparator.comparing(e->e.getUserId())).toList();
  List<String> ids=enrollments.stream().map(e->e.getUserId()).distinct().toList();
  Map<String,User> users=new HashMap<>();
  for(int i=0;i<ids.size();i+=BATCH_SIZE)
   userRepository.findAllByStudentNumberIn(ids.subList(i,Math.min(i+BATCH_SIZE,ids.size())))
       .forEach(u->users.put(u.getStudentNumber(),u));
  return enrollments.stream().filter(e->users.containsKey(e.getUserId())).map(e->{
   var u=users.get(e.getUserId());
   return new StudentExportData(sectionId,e.getId(),u.getStudentNumber(),u.getName(),u.getEmail(),u.getPhone(),u.getMajor(),e.getRole(),e.getStatus(),e.getCreatedAt());
  }).toList();
 }
}
