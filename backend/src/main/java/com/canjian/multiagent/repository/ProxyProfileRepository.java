package com.canjian.multiagent.repository;

import com.canjian.multiagent.model.ProxyProfile;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ProxyProfileRepository extends JpaRepository<ProxyProfile, Long> {
    List<ProxyProfile> findAllByOrderByDefaultConfigDescUpdatedAtDesc();
    Optional<ProxyProfile> findFirstByDefaultConfigTrue();
}
