package com.tradebotai.persistence.repo;

import com.tradebotai.persistence.entity.BotRuntimeStateEntity;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BotRuntimeStateRepository extends JpaRepository<BotRuntimeStateEntity, Short> {
}
