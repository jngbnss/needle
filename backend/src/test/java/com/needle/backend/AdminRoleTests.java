package com.needle.backend;
import com.needle.backend.domain.user.*;
import com.needle.backend.domain.department.*;
import com.needle.backend.domain.document.DocumentException;
import jakarta.persistence.*;
import org.junit.jupiter.api.*;
import org.springframework.test.util.ReflectionTestUtils;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class AdminRoleTests {
 private final UserRepository users=mock(UserRepository.class);
 private final AdminUserService service=new AdminUserService(users,mock(DepartmentRepository.class));
 private User target;
 @BeforeEach void setup() {
  when(users.findById(1L)).thenReturn(java.util.Optional.of(User.initialAdmin("admin","admin@example.test","hash")));
  target=new User("employee","e@example.test","hash",new Department("개발"));target.approve();
  when(users.findByIdForUpdate(2L)).thenReturn(java.util.Optional.of(target));
 }
 @Test void promotesAndDemotesApprovedEmployee() {
  assertEquals(Role.MANAGER,service.changeRole(1L,2L,Role.MANAGER).role());
  assertEquals(Role.EMPLOYEE,service.changeRole(1L,2L,Role.EMPLOYEE).role());
 }
 @Test void cannotGrantOrDemoteAdministrator() {
  assertThrows(DocumentException.class,new org.junit.jupiter.api.function.Executable(){public void execute(){service.changeRole(1L,2L,Role.ADMIN);}});
  when(users.findByIdForUpdate(2L)).thenReturn(java.util.Optional.of(User.initialAdmin("a","a@b.test","hash")));
  assertThrows(DocumentException.class,new org.junit.jupiter.api.function.Executable(){public void execute(){service.changeRole(1L,2L,Role.EMPLOYEE);}});
 }
 @Test void managerNeedsRealDepartmentAndApproval() {
  target=new User("e","e@b.test","hash",null);target.approve();
  when(users.findByIdForUpdate(2L)).thenReturn(java.util.Optional.of(target));
  assertThrows(InvalidDepartmentException.class,new org.junit.jupiter.api.function.Executable(){public void execute(){service.changeRole(1L,2L,Role.MANAGER);}});
  target=new User("e","e@b.test","hash",new Department("개발"));
  when(users.findByIdForUpdate(2L)).thenReturn(java.util.Optional.of(target));
  assertThrows(DocumentException.class,new org.junit.jupiter.api.function.Executable(){public void execute(){service.changeRole(1L,2L,Role.MANAGER);}});
 }
 @Test void nonAdminCannotChangeRoles() {
  when(users.findById(1L)).thenReturn(java.util.Optional.of(target));
  assertThrows(DocumentException.class,new org.junit.jupiter.api.function.Executable(){public void execute(){service.changeRole(1L,2L,Role.MANAGER);}});
 }
}
