package com.vgc.repository;

import com.vgc.entity.User;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface UserRepository extends JpaRepository<User, Long> {
    Optional<User> findByEmail(String email);
    boolean existsByEmail(String email);
    boolean existsByNickname(String nickname);
    Optional<User> findByNickname(String nickname);

    List<User> findByPartyIdOrderByTotalDropsDesc(Long partyId);

    List<User> findByPartyIdOrderByEarnedDropsDesc(Long partyId);

    @Query("SELECT u FROM User u WHERE u.party IS NOT NULL ORDER BY u.totalDrops DESC")
    List<User> findAllWithPartyOrderByTotalDropsDesc();

    @Query("SELECT u FROM User u WHERE u.party IS NOT NULL ORDER BY u.earnedDrops DESC")
    List<User> findAllWithPartyOrderByEarnedDropsDesc();

    @Query("SELECT u.party.id, u.party.name, SUM(u.earnedDrops), COUNT(u) " +
           "FROM User u WHERE u.party IS NOT NULL " +
           "GROUP BY u.party.id, u.party.name " +
           "ORDER BY SUM(u.earnedDrops) DESC")
    List<Object[]> getPartyRankings();

    List<User> findByNicknameIn(List<String> nicknames);

    List<User> findByNicknameContainingIgnoreCase(String keyword);

    List<User> findByNameContainingIgnoreCase(String keyword);

    List<User> findByNameIgnoreCase(String name);

    @Query("SELECT u FROM User u WHERE u.birthMonth = :month AND u.birthDay = :day")
    List<User> findByBirthMonthAndDay(@Param("month") int month, @Param("day") int day);

    @Query("SELECT u FROM User u WHERE u.birthMonth IS NOT NULL AND u.birthDay IS NOT NULL")
    List<User> findAllWithBirthday();

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT u FROM User u WHERE u.id = :id")
    Optional<User> findForUpdateById(@Param("id") Long id);

    /** 사용자 행 잠금(스칼라 조회라 영속성 컨텍스트의 오래된 엔티티와 무관). 시간의 방 직렬화용. */
    @Query(value = "SELECT id FROM users WHERE id = :id FOR UPDATE", nativeQuery = true)
    Optional<Long> lockRowById(@Param("id") Long id);

    /** 원자적 물방울 차감. 잔액 부족이면 0 반환. */
    @org.springframework.data.jpa.repository.Modifying(flushAutomatically = true)
    @Query("UPDATE User u SET u.totalDrops = u.totalDrops - :n WHERE u.id = :id AND u.totalDrops >= :n")
    int deductDrops(@Param("id") Long id, @Param("n") int n);

    @Query("SELECT u.totalDrops FROM User u WHERE u.id = :id")
    Integer findTotalDrops(@Param("id") Long id);
}
