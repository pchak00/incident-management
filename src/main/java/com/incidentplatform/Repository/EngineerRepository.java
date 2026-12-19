package com.incidentplatform.Repository;

import com.incidentplatform.Entity.Engineer;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface EngineerRepository extends JpaRepository<Engineer, Long> {
    Optional<Engineer> findByEmail(String email);

    @Query(value = """
            select exists (
                select 1 from engineers
                where lower(btrim(email) collate "und-x-icu") = lower(btrim(:email) collate "und-x-icu")
            )
            """, nativeQuery = true)
    boolean existsByEmailIdentity(@Param("email") String email);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select engineer from Engineer engineer where engineer.id = :id")
    Optional<Engineer> findByIdForUpdate(@Param("id") long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select engineer from Engineer engineer where engineer.id in :ids order by engineer.id")
    List<Engineer> findAllByIdForUpdate(@Param("ids") Collection<Long> ids);

    @Query("""
            select engineer from Engineer engineer
            left join fetch engineer.roles
            where engineer.id in :ids
            """)
    List<Engineer> findWithRolesByIdIn(@Param("ids") Collection<Long> ids);
}
