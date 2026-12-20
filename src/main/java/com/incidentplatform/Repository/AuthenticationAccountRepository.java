package com.incidentplatform.Repository;

import com.incidentplatform.Entity.AuthenticationAccount;
import com.incidentplatform.Entity.EngineerRole;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface AuthenticationAccountRepository extends JpaRepository<AuthenticationAccount, Long> {
    @Query(value = """
            select account.* from authentication_accounts account
            join engineers engineer on engineer.id = account.engineer_id
            where lower(btrim(engineer.email) collate "und-x-icu") = lower(btrim(:email) collate "und-x-icu")
            """, nativeQuery = true)
    Optional<AuthenticationAccount> findByEmailIdentity(@Param("email") String email);

    @Query("""
            select a.credentialRevision as revision, role as role
            from AuthenticationAccount a left join a.engineer.roles role where a.engineerId = :id
            """)
    List<SessionRole> findSessionRoles(@Param("id") long id);

    @Query("""
            select count(a) > 0 from AuthenticationAccount a join a.engineer.roles role
            where a.engineerId <> :id and role = com.incidentplatform.Entity.EngineerRole.ADMIN
            """)
    boolean existsOtherAdministrator(@Param("id") long id);

    @Query("select a.engineerId from AuthenticationAccount a where a.engineerId in :ids")
    List<Long> findProvisionedEngineerIds(@Param("ids") List<Long> ids);

    interface SessionRole {
        long getRevision();
        EngineerRole getRole();
    }
}
