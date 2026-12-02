package com.qas.server.repository;

import java.util.Optional;
import com.qas.server.entity.Member;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MemberRepository extends JpaRepository<Member, Long> {
    Optional<Member> findByGithubId(long githubId);
}
