package com.banking.repository;

import com.banking.entity.User;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface UserRepository extends JpaRepository<User, Long> {
    Optional<User> findByEmail(String email);
    boolean existsByIdAndSessionVersion(long id, long sessionVersion);
}
