package co.prestalab.auth.service;

import co.prestalab.auth.api.StudentLockSnapshot;
import co.prestalab.auth.api.UserDirectoryService;
import co.prestalab.auth.api.UserSummaryView;
import co.prestalab.auth.entity.User;
import co.prestalab.auth.repository.UserRepository;
import co.prestalab.shared.security.Role;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Implementacion de {@link UserDirectoryService} sobre {@link UserRepository}; nunca expone entidades. */
@Service
@RequiredArgsConstructor
public class UserDirectoryServiceImpl implements UserDirectoryService {

    private final UserRepository users;

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public StudentLockSnapshot lockStudentForUpdate(Long studentId) {
        return users.findActiveByIdForUpdate(studentId)
                .map(user -> new StudentLockSnapshot(user.getId(), user.getFullName(), true))
                .orElseGet(() -> new StudentLockSnapshot(studentId, null, false));
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, UserSummaryView> findSummaries(Collection<Long> userIds) {
        Set<Long> distinct = new LinkedHashSet<>(userIds);
        distinct.remove(null);
        Map<Long, UserSummaryView> summaries = new LinkedHashMap<>();
        if (distinct.isEmpty()) {
            return summaries;
        }
        for (User user : users.findAllById(distinct)) {
            summaries.put(user.getId(), new UserSummaryView(user.getId(), user.getFullName(), user.getEmail()));
        }
        return summaries;
    }

    @Override
    @Transactional(readOnly = true)
    public List<Long> findActiveIdsByRoles(Collection<Role> roles) {
        if (roles == null || roles.isEmpty()) {
            return List.of();
        }
        return users.findActiveIdsByRoleIn(new LinkedHashSet<>(roles));
    }
}
