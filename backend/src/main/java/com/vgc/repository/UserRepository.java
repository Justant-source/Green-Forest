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

    /** 원자적 물방울 증감(하한 없음). earned 는 양수 거래분만 전달. 엔티티 setter+save 대신 이것만 쓴다. */
    @org.springframework.data.jpa.repository.Modifying(flushAutomatically = true)
    @Query("UPDATE User u SET u.totalDrops = u.totalDrops + :n, u.earnedDrops = u.earnedDrops + :earned WHERE u.id = :id")
    int addDrops(@Param("id") Long id, @Param("n") int n, @Param("earned") int earned);

    /**
     * 관리자 회수/조정용 원자적 증감. total_drops·earned_drops 모두 0 미만으로 내려가지 않는다(users CHECK total_drops >= 0 의 최후 방어선).
     * 원장과 잔고를 맞추려면 호출자가 행 잠금 + findTotalDrops 로 실제 적용량을 먼저 계산해 넘겨야 한다.
     */
    @org.springframework.data.jpa.repository.Modifying(flushAutomatically = true)
    @Query("UPDATE User u SET u.totalDrops = CASE WHEN u.totalDrops + :n < 0 THEN 0 ELSE u.totalDrops + :n END, "
         + "u.earnedDrops = CASE WHEN u.earnedDrops + :earned < 0 THEN 0 ELSE u.earnedDrops + :earned END "
         + "WHERE u.id = :id")
    int adjustDropsClamped(@Param("id") Long id, @Param("n") int n, @Param("earned") int earned);

    @Query("SELECT u.totalDrops FROM User u WHERE u.id = :id")
    Integer findTotalDrops(@Param("id") Long id);

    @Query("SELECT u.earnedDrops FROM User u WHERE u.id = :id")
    Integer findEarnedDrops(@Param("id") Long id);
}
