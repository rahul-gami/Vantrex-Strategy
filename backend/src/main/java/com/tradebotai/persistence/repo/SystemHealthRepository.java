package com.tradebotai.persistence.repo;

import com.tradebotai.persistence.entity.SystemHealthEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface SystemHealthRepository extends JpaRepository<SystemHealthEntity, String> {
    List<SystemHealthEntity> findAllByOrderByComponentAsc();
}
