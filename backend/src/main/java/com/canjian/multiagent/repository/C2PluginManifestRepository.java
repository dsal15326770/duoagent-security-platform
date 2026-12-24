package com.canjian.multiagent.repository;

import com.canjian.multiagent.model.C2PluginManifest;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface C2PluginManifestRepository extends JpaRepository<C2PluginManifest, Long> {
    List<C2PluginManifest> findAllByOrderByUploadedAtDesc();
}
