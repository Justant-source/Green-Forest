package com.vgc.controller;

import com.vgc.entity.*;
import com.vgc.repository.PartyRepository;
import com.vgc.repository.UserRepository;
import com.vgc.repository.DropTransactionRepository;
import com.vgc.repository.PostRepository;
import com.vgc.repository.AttendanceCheckinRepository;
import com.vgc.repository.AttendancePhraseRepository;
import com.vgc.repository.GachaPrizeRepository;
import com.vgc.repository.GachaDrawRepository;
import com.vgc.repository.AnnouncementRepository;
import com.vgc.repository.BirthdayAcknowledgementRepository;
import com.vgc.service.CategoryService;
import com.vgc.service.DropService;
import com.vgc.service.NotificationService;
import com.vgc.service.QuestService;
import com.vgc.service.AttendanceService;
import com.vgc.service.AttendanceDrawCoordinator;
import com.vgc.service.GachaService;
import com.vgc.service.ImageStorageService;
import com.vgc.service.PostService;
import com.vgc.service.CommentService;
import com.vgc.service.SystemSettingService;
import com.vgc.util.BirthMonthDay;
import com.vgc.util.AppTime;
import com.vgc.repository.CommentRepository;
import com.vgc.repository.PostLikeRepository;
import com.vgc.entity.Comment;
import com.vgc.entity.PostLike;
import com.vgc.dto.CommentRequest;
import com.vgc.dto.CategoryRequestResponse;
import com.vgc.dto.CategoryResponse;
import com.vgc.dto.AdminCreatePrizeRequest;
import com.vgc.dto.AdminUpdatePrizeRequest;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.math.BigDecimal;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.*;

@RestController
@RequestMapping("/api/admin")
public class AdminController {
    private final CategoryService categoryService;
    private final UserRepository userRepository;
    private final DropService dropService;
    private final QuestService questService;
    private final PartyRepository partyRepository;
    private final DropTransactionRepository dropTransactionRepository;
    private final PostRepository postRepository;
    private final NotificationService notificationService;
    private final PasswordEncoder passwordEncoder;
    private final AttendanceCheckinRepository attendanceCheckinRepository;
    private final AttendancePhraseRepository attendancePhraseRepository;
    private final AttendanceService attendanceService;
    private final AttendanceDrawCoordinator attendanceDrawCoordinator;
    private final GachaPrizeRepository gachaPrizeRepository;
    private final GachaDrawRepository gachaDrawRepository;
    private final GachaService gachaService;
    private final AnnouncementRepository announcementRepository;
    private final BirthdayAcknowledgementRepository birthdayAcknowledgementRepository;
    private final ImageStorageService imageStorageService;
    private final PostService postService;
    private final com.vgc.service.SurveyDeliveryService surveyDeliveryService;
    private final CommentService commentService;
    private final CommentRepository commentRepository;
    private final PostLikeRepository postLikeRepository;
    private final SystemSettingService systemSettingService;

    @PersistenceContext
    private EntityManager entityManager;

    public AdminController(CategoryService categoryService, UserRepository userRepository,
                           DropService dropService, QuestService questService,
                           PartyRepository partyRepository,
                           DropTransactionRepository dropTransactionRepository,
                           PostRepository postRepository,
                           NotificationService notificationService,
                           PasswordEncoder passwordEncoder,
                           AttendanceCheckinRepository attendanceCheckinRepository,
                           AttendancePhraseRepository attendancePhraseRepository,
                           AttendanceService attendanceService,
                           AttendanceDrawCoordinator attendanceDrawCoordinator,
                           GachaPrizeRepository gachaPrizeRepository,
                           GachaDrawRepository gachaDrawRepository,
                           GachaService gachaService,
                           AnnouncementRepository announcementRepository,
                           BirthdayAcknowledgementRepository birthdayAcknowledgementRepository,
                           ImageStorageService imageStorageService,
                           PostService postService,
                           com.vgc.service.SurveyDeliveryService surveyDeliveryService,
                           CommentService commentService,
                           CommentRepository commentRepository,
                           PostLikeRepository postLikeRepository,
                           SystemSettingService systemSettingService) {
        this.categoryService = categoryService;
        this.userRepository = userRepository;
        this.dropService = dropService;
        this.questService = questService;
        this.partyRepository = partyRepository;
        this.dropTransactionRepository = dropTransactionRepository;
        this.postRepository = postRepository;
        this.notificationService = notificationService;
        this.passwordEncoder = passwordEncoder;
        this.attendanceCheckinRepository = attendanceCheckinRepository;
        this.attendancePhraseRepository = attendancePhraseRepository;
        this.attendanceService = attendanceService;
        this.attendanceDrawCoordinator = attendanceDrawCoordinator;
        this.gachaPrizeRepository = gachaPrizeRepository;
        this.gachaDrawRepository = gachaDrawRepository;
        this.gachaService = gachaService;
        this.announcementRepository = announcementRepository;
        this.birthdayAcknowledgementRepository = birthdayAcknowledgementRepository;
        this.imageStorageService = imageStorageService;
        this.postService = postService;
        this.surveyDeliveryService = surveyDeliveryService;
        this.commentService = commentService;
        this.commentRepository = commentRepository;
        this.postLikeRepository = postLikeRepository;
        this.systemSettingService = systemSettingService;
    }

    private User getAdminUser(Authentication authentication) {
        User user = userRepository.findByEmail(authentication.getName())
                .orElseThrow(() -> new RuntimeException("User not found"));
        if (!"ADMIN".equals(user.getRole())) {
            throw new RuntimeException("관리자 권한이 필요합니다.");
        }
        return user;
    }

    // ========== 카테고리 관리 (기존) ==========

    @GetMapping("/categories")
    public List<CategoryResponse> getCategories(Authentication authentication) {
        getAdminUser(authentication);
        return categoryService.getAllCategories();
    }

    @PostMapping("/categories")
    public ResponseEntity<CategoryResponse> createCategory(
            @RequestBody Map<String, Object> body, Authentication authentication) {
        getAdminUser(authentication);
        String name = (String) body.get("name");
        String label = (String) body.get("label");
        String color = (String) body.get("color");
        boolean hasStatus = Boolean.TRUE.equals(body.get("hasStatus"));
        return ResponseEntity.ok(categoryService.createCategory(name, label, color, hasStatus));
    }

    @DeleteMapping("/categories/{id}")
    public ResponseEntity<Void> deleteCategory(@PathVariable Long id, Authentication authentication) {
        getAdminUser(authentication);
        categoryService.deleteCategory(id);
        return ResponseEntity.ok().build();
    }

    @GetMapping("/category-requests")
    public List<CategoryRequestResponse> getPendingRequests(Authentication authentication) {
        getAdminUser(authentication);
        return categoryService.getPendingRequests();
    }

    @PostMapping("/category-requests/{id}/approve")
    public ResponseEntity<CategoryResponse> approveRequest(
            @PathVariable Long id, @RequestBody Map<String, Object> body, Authentication authentication) {
        getAdminUser(authentication);
        String label = (String) body.get("label");
        String color = (String) body.get("color");
        boolean hasStatus = Boolean.TRUE.equals(body.get("hasStatus"));
        return ResponseEntity.ok(categoryService.approveRequest(id, label, color, hasStatus));
    }

    @PostMapping("/category-requests/{id}/reject")
    public ResponseEntity<CategoryRequestResponse> rejectRequest(
            @PathVariable Long id, @RequestBody Map<String, String> body, Authentication authentication) {
        getAdminUser(authentication);
        String reason = body.getOrDefault("reason", "");
        return ResponseEntity.ok(categoryService.rejectRequest(id, reason));
    }

    // ========== 물방울 수동 지급/차감 ==========

    @GetMapping("/drops/history")
    public Page<Map<String, Object>> getUserDropHistory(
            @RequestParam Long userId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "30") int size,
            Authentication authentication) {
        getAdminUser(authentication);
        return dropTransactionRepository.findByUserIdOrderByCreatedAtDesc(userId, PageRequest.of(page, size))
                .map(tx -> {
                    Map<String, Object> map = new LinkedHashMap<>();
                    map.put("id", tx.getId());
                    map.put("amount", tx.getAmount());
                    map.put("reasonType", tx.getReasonType().name());
                    map.put("reasonLabel", tx.getReasonType().getLabel());
                    map.put("reasonDetail", tx.getReasonDetail());
                    map.put("relatedPostId", tx.getRelatedPostId());
                    map.put("relatedQuestId", tx.getRelatedQuestId());
                    map.put("createdAt", tx.getCreatedAt().toString());
                    return map;
                });
    }

    @PostMapping("/drops/award")
    public Map<String, String> awardDrops(@RequestBody Map<String, Object> body, Authentication authentication) {
        User admin = getAdminUser(authentication);
        Long userId = ((Number) body.get("userId")).longValue();
        int amount = ((Number) body.get("amount")).intValue();
        String reason = (String) body.get("reason");

        User target = userRepository.findById(userId)
                .orElseThrow(() -> new RuntimeException("유저를 찾을 수 없습니다."));
        dropService.gmManualAward(admin, target, amount, reason);
        return Map.of("status", "awarded", "newTotal", String.valueOf(target.getTotalDrops()));
    }

    @PostMapping("/drops/deduct")
    public Map<String, String> deductDrops(@RequestBody Map<String, Object> body, Authentication authentication) {
        User admin = getAdminUser(authentication);
        Long userId = ((Number) body.get("userId")).longValue();
        int amount = ((Number) body.get("amount")).intValue();
        String reason = (String) body.get("reason");

        User target = userRepository.findById(userId)
                .orElseThrow(() -> new RuntimeException("유저를 찾을 수 없습니다."));
        dropService.gmManualAward(admin, target, -Math.abs(amount), reason);
        return Map.of("status", "deducted", "newTotal", String.valueOf(target.getTotalDrops()));
    }

    // ========== 퀘스트 관리 ==========

    @PostMapping("/quests")
    public Map<String, Object> createQuest(@RequestBody Map<String, Object> body, Authentication authentication) {
        User admin = getAdminUser(authentication);
        Quest quest = questService.createQuest(
                admin,
                (String) body.get("title"),
                (String) body.get("description"),
                ((Number) body.get("rewardDrops")).intValue(),
                LocalDate.parse((String) body.get("startDate")),
                LocalDate.parse((String) body.get("endDate")),
                (String) body.getOrDefault("targetType", "전체"),
                body.get("targetPartyId") != null ? ((Number) body.get("targetPartyId")).longValue() : null,
                body.get("maxCompletionsPerUser") != null ? ((Number) body.get("maxCompletionsPerUser")).intValue() : 1,
                Boolean.TRUE.equals(body.get("isVoteType"))
        );
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("id", quest.getId());
        result.put("title", quest.getTitle());
        result.put("status", "created");
        return result;
    }

    @PutMapping("/quests/{id}")
    public Map<String, String> updateQuest(@PathVariable Long id,
                                            @RequestBody Map<String, Object> body,
                                            Authentication authentication) {
        getAdminUser(authentication);
        questService.updateQuest(id,
                (String) body.get("title"),
                (String) body.get("description"),
                ((Number) body.get("rewardDrops")).intValue(),
                LocalDate.parse((String) body.get("startDate")),
                LocalDate.parse((String) body.get("endDate")),
                (String) body.getOrDefault("targetType", "전체"),
                body.get("targetPartyId") != null ? ((Number) body.get("targetPartyId")).longValue() : null,
                body.get("maxCompletionsPerUser") != null ? ((Number) body.get("maxCompletionsPerUser")).intValue() : 1,
                body.get("isActive") == null || Boolean.TRUE.equals(body.get("isActive"))
        );
        return Map.of("status", "updated");
    }

    @DeleteMapping("/quests/{id}")
    public Map<String, String> deleteQuest(@PathVariable Long id, Authentication authentication) {
        getAdminUser(authentication);
        questService.deleteQuest(id);
        return Map.of("status", "deleted");
    }

    // ========== 유저 관리 ==========

    @GetMapping("/users")
    public List<Map<String, Object>> getAllUsers(Authentication authentication) {
        getAdminUser(authentication);
        List<User> users = userRepository.findAll();
        List<Map<String, Object>> result = new ArrayList<>();
        for (User u : users) {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("id", u.getId());
            map.put("email", u.getEmail());
            map.put("nickname", u.getNickname());
            map.put("name", u.getName());
            map.put("role", u.getRole());
            map.put("plantType", u.getPlantType() != null ? u.getPlantType().name() : null);
            map.put("plantName", u.getPlantName());
            map.put("jobClass", u.getJobClass() != null ? u.getJobClass().name() : null);
            map.put("partyId", u.getParty() != null ? u.getParty().getId() : null);
            map.put("partyName", u.getParty() != null ? u.getParty().getName() : null);
            map.put("totalDrops", u.getTotalDrops());
            map.put("birthMonth", u.getBirthMonth());
            map.put("birthDay", u.getBirthDay());
            result.add(map);
        }
        return result;
    }

    @PutMapping("/users/{id}")
    public Map<String, String> updateUser(@PathVariable Long id,
                                           @RequestBody Map<String, Object> body,
                                           Authentication authentication) {
        getAdminUser(authentication);
        User user = userRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("유저를 찾을 수 없습니다."));

        if (body.containsKey("partyId")) {
            if (body.get("partyId") == null) {
                user.setParty(null);
            } else {
                Long partyId = ((Number) body.get("partyId")).longValue();
                Party party = partyRepository.findById(partyId)
                        .orElseThrow(() -> new RuntimeException("파티를 찾을 수 없습니다."));
                user.setParty(party);
            }
        }

        if (body.containsKey("plantType")) {
            if (body.get("plantType") == null) {
                // 관리자가 plantType을 null로 설정 → 잠금 해제 (유저가 재선택 가능)
                user.setPlantType(null);
                user.setPlantLocked(false);
                user.setJobClass(null);
                user.setElement(null);
                user.setDifficulty(null);
                user.setExpMultiplier(new java.math.BigDecimal("1.00"));
            } else {
                PlantType plantType = PlantType.valueOf((String) body.get("plantType"));
                user.setPlantType(plantType);
                user.setPlantLocked(true);
                // 식물→직업군 자동 매핑
                applyPlantJobMapping(user, plantType);
            }
        }

        if (body.containsKey("nickname")) {
            String nickname = (String) body.get("nickname");
            if (nickname != null && !nickname.isBlank() && !nickname.equals(user.getNickname())) {
                userRepository.findByNickname(nickname).ifPresent(exist -> {
                    if (!exist.getId().equals(user.getId())) {
                        throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 사용 중인 닉네임입니다.");
                    }
                });
                user.setNickname(nickname);
            }
        }

        if (body.containsKey("name")) {
            user.setName((String) body.get("name"));
        }

        if (body.containsKey("email")) {
            String email = (String) body.get("email");
            if (email != null && !email.isBlank() && !email.equals(user.getEmail())) {
                String loginId = email.trim();
                if (loginId.length() > 20) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "아이디는 20자 이하여야 합니다.");
                }
                userRepository.findByEmail(loginId).ifPresent(exist -> {
                    if (!exist.getId().equals(user.getId())) {
                        throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 사용 중인 아이디입니다.");
                    }
                });
                user.setEmail(loginId);
            }
        }

        if (body.containsKey("role")) {
            String role = (String) body.get("role");
            if (role != null && (role.equals("USER") || role.equals("ADMIN"))) {
                user.setRole(role);
            }
        }

        if (body.containsKey("birthMonth") || body.containsKey("birthDay")) {
            Object monthObj = body.get("birthMonth");
            Object dayObj = body.get("birthDay");
            if ((monthObj == null || (monthObj instanceof String s && s.isBlank()))
                    && (dayObj == null || (dayObj instanceof String s2 && s2.isBlank()))) {
                user.setBirthMonth(null);
                user.setBirthDay(null);
            } else {
                Integer month = monthObj instanceof Number n ? n.intValue()
                        : monthObj != null ? Integer.parseInt(monthObj.toString()) : user.getBirthMonth();
                Integer day = dayObj instanceof Number n ? n.intValue()
                        : dayObj != null ? Integer.parseInt(dayObj.toString()) : user.getBirthDay();
                BirthMonthDay.requireValid(month, day);
                user.setBirthMonth(month);
                user.setBirthDay(day);
            }
        }

        userRepository.save(user);
        return Map.of("status", "updated");
    }

    @DeleteMapping("/users/{id}")
    @Transactional
    public Map<String, String> deleteUser(@PathVariable Long id, Authentication authentication) {
        User admin = getAdminUser(authentication);
        if (admin.getId().equals(id)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "본인은 삭제할 수 없습니다.");
        }
        User target = userRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "유저를 찾을 수 없습니다."));

        // 1) 이 유저가 작성한 글 먼저 삭제 (하위 엔티티까지 정리)
        List<com.vgc.entity.Post> authored = postRepository.findByAuthorIdOrderByCreatedAtDesc(id,
                PageRequest.of(0, Integer.MAX_VALUE)).getContent();
        for (com.vgc.entity.Post p : authored) {
            postService.deletePost(p.getId(), admin);
        }

        // 2) 다른 유저 게시글에서 이 유저의 상호작용/개인 데이터 정리
        // comments: parent_id 자기참조 FK → 자식 댓글 연결 해제 후 본인 댓글 삭제
        entityManager.createNativeQuery("""
                UPDATE comments c
                INNER JOIN comments p ON c.parent_id = p.id
                SET c.parent_id = NULL
                WHERE p.author_id = :uid
                """).setParameter("uid", id).executeUpdate();

        String[] deletes = {
            "DELETE FROM comments WHERE author_id = :uid",
            "DELETE FROM post_likes WHERE user_id = :uid",
            "DELETE FROM post_tags WHERE tagged_user_id = :uid",
            "DELETE FROM bookmarks WHERE user_id = :uid",
            "DELETE FROM notifications WHERE user_id = :uid",
            "DELETE FROM drop_transactions WHERE user_id = :uid",
            "DELETE FROM quest_completions WHERE user_id = :uid",
            "DELETE FROM quest_completion_log WHERE user_id = :uid",
            "DELETE FROM gacha_draws WHERE user_id = :uid",
            "DELETE FROM attendance_checkins WHERE user_id = :uid",
            "DELETE FROM plant_growth WHERE user_id = :uid",
            "DELETE FROM weekly_reports WHERE user_id = :uid",
            "DELETE FROM votes WHERE user_id = :uid OR voted_for_user_id = :uid",
            "DELETE FROM category_requests WHERE requester_id = :uid",
            "DELETE FROM messages WHERE sender_id = :uid",
            "DELETE FROM messages WHERE conversation_id IN (SELECT id FROM conversations WHERE user1_id = :uid OR user2_id = :uid)",
            "DELETE FROM conversations WHERE user1_id = :uid OR user2_id = :uid",
            "DELETE FROM birthday_acknowledgement WHERE admin_user_id = :uid OR target_user_id = :uid",
            "DELETE FROM growth_score_log WHERE user_id = :uid",
            "DELETE FROM survey_deliveries WHERE user_id = :uid",
            "DELETE FROM survey_votes WHERE user_id = :uid",
            "UPDATE survey_options SET added_by_user_id = NULL WHERE added_by_user_id = :uid",
            "DELETE FROM event_participations WHERE user_id = :uid",
            "UPDATE photo_bingo_cells SET scored_by = NULL WHERE scored_by = :uid",
            "DELETE FROM photo_bingo_cells WHERE submission_id IN (SELECT id FROM photo_bingo_submissions WHERE user_id = :uid)",
            "DELETE FROM photo_bingo_submissions WHERE user_id = :uid",
            "DELETE FROM photo_exhibition_votes WHERE voter_id = :uid",
            "DELETE FROM photo_exhibition_votes WHERE submission_id IN (SELECT id FROM photo_exhibition_submissions WHERE user_id = :uid)",
            "DELETE FROM photo_exhibition_images WHERE submission_id IN (SELECT id FROM photo_exhibition_submissions WHERE user_id = :uid)",
            "DELETE FROM photo_exhibition_reward_grants WHERE user_id = :uid",
            "DELETE FROM photo_exhibition_submissions WHERE user_id = :uid"
        };
        for (String sql : deletes) {
            entityManager.createNativeQuery(sql).setParameter("uid", id).executeUpdate();
        }

        // 3) 이 유저가 만든 퀘스트/이벤트는 관리자로 재할당
        entityManager.createNativeQuery("UPDATE quests SET created_by = :aid WHERE created_by = :uid")
                .setParameter("aid", admin.getId())
                .setParameter("uid", id)
                .executeUpdate();
        entityManager.createNativeQuery("UPDATE events SET created_by = :aid WHERE created_by = :uid")
                .setParameter("aid", admin.getId())
                .setParameter("uid", id)
                .executeUpdate();

        // 4) 유저 본인 삭제
        userRepository.delete(target);
        return Map.of("status", "deleted");
    }

    private void applyPlantJobMapping(User user, PlantType plantType) {
        switch (plantType) {
            case TABLE_PALM -> {
                user.setJobClass(JobClass.TANKER);
                user.setElement(Element.EARTH);
                user.setDifficulty(Difficulty.EASY);
                user.setExpMultiplier(Difficulty.EASY.getMultiplier());
            }
            case SPATHIPHYLLUM -> {
                user.setJobClass(JobClass.HEALER);
                user.setElement(Element.WATER);
                user.setDifficulty(Difficulty.EASY);
                user.setExpMultiplier(Difficulty.EASY.getMultiplier());
            }
            case HONG_KONG_PALM -> {
                user.setJobClass(JobClass.BUFFER);
                user.setElement(Element.WIND);
                user.setDifficulty(Difficulty.NORMAL);
                user.setExpMultiplier(Difficulty.NORMAL.getMultiplier());
            }
            case ORANGE_JASMINE -> {
                user.setJobClass(JobClass.DEALER);
                user.setElement(Element.FIRE);
                user.setDifficulty(Difficulty.HARD);
                user.setExpMultiplier(Difficulty.HARD.getMultiplier());
            }
        }
    }

    @PostMapping("/users/{id}/reset-password")
    public Map<String, String> resetUserPassword(@PathVariable Long id, Authentication authentication) {
        getAdminUser(authentication);
        User user = userRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("유저를 찾을 수 없습니다."));

        String tempPassword = String.format("%04d", new java.util.Random().nextInt(10000));
        user.setPassword(passwordEncoder.encode(tempPassword));
        userRepository.save(user);

        return Map.of("status", "reset", "tempPassword", tempPassword);
    }

    // ========== 파티 관리 ==========

    @GetMapping("/parties")
    public List<Map<String, Object>> getParties(Authentication authentication) {
        getAdminUser(authentication);
        List<Party> parties = partyRepository.findAll();
        List<Map<String, Object>> result = new ArrayList<>();
        for (Party p : parties) {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("id", p.getId());
            map.put("name", p.getName());
            map.put("createdAt", p.getCreatedAt().toString());
            List<User> members = userRepository.findByPartyIdOrderByTotalDropsDesc(p.getId());
            map.put("memberCount", members.size());
            result.add(map);
        }
        return result;
    }

    @PostMapping("/parties")
    public Map<String, Object> createParty(@RequestBody Map<String, String> body, Authentication authentication) {
        getAdminUser(authentication);
        Party party = new Party();
        party.setName(body.get("name"));
        Party saved = partyRepository.save(party);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("id", saved.getId());
        result.put("name", saved.getName());
        result.put("status", "created");
        return result;
    }

    @PutMapping("/parties/{id}")
    public Map<String, String> updateParty(@PathVariable Long id,
                                            @RequestBody Map<String, String> body,
                                            Authentication authentication) {
        getAdminUser(authentication);
        Party party = partyRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("파티를 찾을 수 없습니다."));
        party.setName(body.get("name"));
        partyRepository.save(party);
        return Map.of("status", "updated");
    }

    @DeleteMapping("/parties/{id}")
    public Map<String, String> deleteParty(@PathVariable Long id, Authentication authentication) {
        getAdminUser(authentication);
        partyRepository.deleteById(id);
        return Map.of("status", "deleted");
    }

    // ========== 통계 대시보드 ==========

    @GetMapping("/stats")
    public Map<String, Object> getStats(Authentication authentication) {
        getAdminUser(authentication);

        Map<String, Object> stats = new LinkedHashMap<>();

        // 전체 유저 수
        stats.put("totalUsers", userRepository.count());

        // 이번 달 통계 (KST)
        YearMonth currentMonth = AppTime.currentMonthKst();
        LocalDateTime[] monthRange = AppTime.kstMonthRange(currentMonth);
        LocalDateTime monthStart = monthRange[0];
        LocalDateTime monthEnd = monthRange[1];

        // 이번 달 글 작성 수
        stats.put("monthlyPosts", postRepository.count()); // 전체 글 수 (간단 버전)

        // 이번 달 물방울 발행 총량
        stats.put("monthlyDropsIssued", dropTransactionRepository.sumPositiveAmountByPeriod(monthStart, monthEnd));

        // 이번 달 거래 건수
        stats.put("monthlyTransactions", dropTransactionRepository.countByPeriod(monthStart, monthEnd));

        // 파티별 물방울
        List<Object[]> partyRankings = userRepository.getPartyRankings();
        List<Map<String, Object>> partyStats = new ArrayList<>();
        for (Object[] row : partyRankings) {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("partyId", row[0]);
            entry.put("partyName", row[1]);
            entry.put("totalDrops", ((Number) row[2]).longValue());
            entry.put("memberCount", ((Number) row[3]).longValue());
            partyStats.add(entry);
        }
        stats.put("partyStats", partyStats);

        return stats;
    }

    // ========== 공지사항 ==========

    @GetMapping("/announcements")
    public ResponseEntity<List<com.vgc.dto.AnnouncementResponse>> listAnnouncements(Authentication authentication) {
        getAdminUser(authentication);
        return ResponseEntity.ok(announcementRepository.findAllByOrderByCreatedAtDesc().stream().map(com.vgc.dto.AnnouncementResponse::from).toList());
    }

    @PostMapping("/announcements")
    public ResponseEntity<com.vgc.dto.AnnouncementResponse> createAnnouncement(
            @RequestBody com.vgc.dto.AdminAnnouncementRequest body,
            Authentication authentication) {
        getAdminUser(authentication);
        com.vgc.entity.Announcement ann = new com.vgc.entity.Announcement();
        if (body.getTitle() == null || body.getTitle().isBlank() || body.getContent() == null || body.getContent().isBlank()) throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST, "제목과 내용은 필수입니다.");
        ann.setTitle(body.getTitle().trim());
        ann.setContent(body.getContent().trim());
        ann.setActive(false);
        String typeStr = body.getType();
        try { ann.setType(typeStr == null ? com.vgc.entity.AnnouncementType.MANUAL : com.vgc.entity.AnnouncementType.valueOf(typeStr)); } catch (IllegalArgumentException ex) { throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST, "유효하지 않은 공지 유형입니다."); }
        if (ann.getType() == com.vgc.entity.AnnouncementType.EVENT) {
            if (body.getRelatedUrl() == null || !body.getRelatedUrl().matches("^/events/[1-9][0-9]*$")) throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST, "이벤트 링크는 /events/{id} 형식이어야 합니다.");
            ann.setRelatedEventUrl(body.getRelatedUrl()); ann.setRelatedLabel(body.getRelatedLabel() == null || body.getRelatedLabel().isBlank() ? "이벤트 보기" : body.getRelatedLabel().trim());
        }
        if (body.getExpiresAt() != null && !body.getExpiresAt().isBlank()) try { java.time.LocalDateTime expires = java.time.LocalDateTime.parse(body.getExpiresAt()); if (!expires.isAfter(java.time.LocalDateTime.now(java.time.ZoneId.of("Asia/Seoul")))) throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST, "만료 시각은 미래여야 합니다."); ann.setExpiresAt(expires); } catch (java.time.format.DateTimeParseException ex) { throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST, "만료 시각 형식이 올바르지 않습니다."); }
        return ResponseEntity.ok(com.vgc.dto.AnnouncementResponse.from(announcementRepository.save(ann)));
    }

    @PutMapping("/announcements/{id}")
    @org.springframework.transaction.annotation.Transactional
    public ResponseEntity<com.vgc.dto.AnnouncementResponse> updateAnnouncement(
            @PathVariable Long id,
            @RequestBody com.vgc.dto.AdminAnnouncementRequest body,
            Authentication authentication) {
        getAdminUser(authentication);
        com.vgc.entity.Announcement ann = announcementRepository.findById(id)
                .orElseThrow(() -> new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND, "공지 없음"));
        if (body.getTitle() == null || body.getTitle().isBlank() || body.getContent() == null || body.getContent().isBlank())
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST, "제목과 내용은 필수입니다.");
        ann.setTitle(body.getTitle().trim());
        ann.setContent(body.getContent().trim());
        if (ann.getType() != com.vgc.entity.AnnouncementType.BIRTHDAY) {
            String typeStr = body.getType();
            try {
                ann.setType(typeStr == null ? com.vgc.entity.AnnouncementType.MANUAL : com.vgc.entity.AnnouncementType.valueOf(typeStr));
            } catch (IllegalArgumentException ex) {
                throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST, "유효하지 않은 공지 유형입니다.");
            }
            if (ann.getType() == com.vgc.entity.AnnouncementType.EVENT) {
                if (body.getRelatedUrl() == null || !body.getRelatedUrl().matches("^/events/[1-9][0-9]*$"))
                    throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST, "이벤트 링크는 /events/{id} 형식이어야 합니다.");
                ann.setRelatedEventUrl(body.getRelatedUrl());
                ann.setRelatedLabel(body.getRelatedLabel() == null || body.getRelatedLabel().isBlank() ? "이벤트 보기" : body.getRelatedLabel().trim());
            } else {
                ann.setRelatedEventUrl(null);
                ann.setRelatedLabel(null);
            }
        }
        if (body.getExpiresAt() != null) {
            if (body.getExpiresAt().isBlank()) {
                ann.setExpiresAt(null);
            } else {
                try {
                    java.time.LocalDateTime expires = java.time.LocalDateTime.parse(body.getExpiresAt());
                    if (!expires.isAfter(java.time.LocalDateTime.now(java.time.ZoneId.of("Asia/Seoul"))))
                        throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST, "만료 시각은 미래여야 합니다.");
                    ann.setExpiresAt(expires);
                } catch (java.time.format.DateTimeParseException ex) {
                    throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST, "만료 시각 형식이 올바르지 않습니다.");
                }
            }
        }
        return ResponseEntity.ok(com.vgc.dto.AnnouncementResponse.from(announcementRepository.save(ann)));
    }

    @PatchMapping("/announcements/{id}/activate")
    @org.springframework.transaction.annotation.Transactional
    public ResponseEntity<com.vgc.dto.AnnouncementResponse> activateAnnouncement(
            @PathVariable Long id, Authentication authentication) {
        getAdminUser(authentication);
        com.vgc.entity.Announcement ann = announcementRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("공지 없음"));
        // 같은 type의 기존 활성 공지만 비활성화 (다른 type 공지는 유지)
        announcementRepository.deactivateAllByType(ann.getType());
        ann.setActive(true);
        return ResponseEntity.ok(com.vgc.dto.AnnouncementResponse.from(announcementRepository.save(ann)));
    }

    @DeleteMapping("/announcements/deactivate-all")
    @org.springframework.transaction.annotation.Transactional
    public ResponseEntity<Void> deactivateAllAnnouncements(Authentication authentication) {
        getAdminUser(authentication);
        announcementRepository.deactivateAll();
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/announcements/{id}")
    @org.springframework.transaction.annotation.Transactional
    public ResponseEntity<Void> deleteAnnouncement(
            @PathVariable Long id, Authentication authentication) {
        getAdminUser(authentication);
        announcementRepository.deleteById(id);
        return ResponseEntity.noContent().build();
    }

    // ===== 출석 관리 =====

    @GetMapping("/attendance/stats")
    public ResponseEntity<Map<String, Object>> attendanceStats(
            @RequestParam String from, @RequestParam String to) {
        LocalDate fromDate = LocalDate.parse(from);
        LocalDate toDate = LocalDate.parse(to);
        long total = attendanceCheckinRepository.countByCheckinDateBetween(fromDate, toDate);
        List<Object[]> topUsers = attendanceCheckinRepository.findTopAttendanceUsers(fromDate, toDate);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("totalCheckins", total);
        result.put("from", from);
        result.put("to", to);
        return ResponseEntity.ok(result);
    }

    @GetMapping("/attendance/ranking")
    public ResponseEntity<List<Map<String, Object>>> attendanceRanking(
            @RequestParam String from, @RequestParam String to) {
        LocalDate fromDate = LocalDate.parse(from);
        LocalDate toDate = LocalDate.parse(to);
        List<Object[]> rows = attendanceCheckinRepository.findTopAttendanceUsers(fromDate, toDate);
        List<Map<String, Object>> ranking = rows.stream().map(row -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("userId", row[0]);
            m.put("nickname", row[1]);
            m.put("count", row[2]);
            return m;
        }).collect(java.util.stream.Collectors.toList());
        return ResponseEntity.ok(ranking);
    }

    @PostMapping("/attendance/draw-winner")
    public ResponseEntity<Map<String, Object>> drawWinner(@RequestParam String date) {
        LocalDate d = LocalDate.parse(date);
        return ResponseEntity.ok(attendanceDrawCoordinator.draw(d));
    }

    @GetMapping("/attendance/winners")
    public ResponseEntity<List<Map<String, Object>>> getWinners(
            @RequestParam String from, @RequestParam String to) {
        List<AttendanceCheckin> winners = attendanceCheckinRepository.findWinnersBetween(
                LocalDate.parse(from), LocalDate.parse(to));
        List<Map<String, Object>> result = winners.stream().map(c -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("date", c.getCheckinDate().toString());
            m.put("userId", c.getUser().getId());
            m.put("nickname", c.getUser().getNickname());
            m.put("email", c.getUser().getEmail());
            m.put("checkinAt", c.getCheckinAt().toString());
            m.put("message", c.getMessage());
            return m;
        }).collect(java.util.stream.Collectors.toList());
        return ResponseEntity.ok(result);
    }

    @PostMapping("/attendance/phrases")
    public ResponseEntity<AttendancePhrase> createPhrase(@RequestBody Map<String, String> body) {
        AttendancePhrase p = new AttendancePhrase();
        p.setPhrase(body.get("phrase"));
        p.setCategory(body.getOrDefault("category", "GENERAL"));
        return ResponseEntity.ok(attendancePhraseRepository.save(p));
    }

    @PutMapping("/attendance/phrases/{id}")
    public ResponseEntity<AttendancePhrase> updatePhrase(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        AttendancePhrase p = attendancePhraseRepository.findById(id)
                .orElseThrow(() -> new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND));
        if (body.containsKey("phrase")) p.setPhrase((String) body.get("phrase"));
        if (body.containsKey("category")) p.setCategory((String) body.get("category"));
        if (body.containsKey("active")) p.setActive((Boolean) body.get("active"));
        return ResponseEntity.ok(attendancePhraseRepository.save(p));
    }

    @DeleteMapping("/attendance/phrases/{id}")
    public ResponseEntity<Void> deletePhrase(@PathVariable Long id) {
        attendancePhraseRepository.deleteById(id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/attendance/phrases")
    public ResponseEntity<List<AttendancePhrase>> listPhrases() {
        return ResponseEntity.ok(attendancePhraseRepository.findAll());
    }

    @GetMapping("/attendance/deliveries")
    public ResponseEntity<List<com.vgc.dto.AdminAttendanceDeliveryDto>> listAttendanceDeliveries(
            @RequestParam(defaultValue = "PENDING") String status) {
        com.vgc.entity.AttendanceDeliveryStatus s =
                com.vgc.entity.AttendanceDeliveryStatus.valueOf(status);
        return ResponseEntity.ok(attendanceService.listDeliveries(s));
    }

    @PatchMapping("/attendance/deliveries/{checkinId}/deliver")
    public ResponseEntity<com.vgc.dto.AdminAttendanceDeliveryDto> markAttendanceDelivered(
            @PathVariable Long checkinId,
            @RequestBody(required = false) Map<String, String> body,
            Authentication authentication) {
        User admin = getAdminUser(authentication);
        String memo = body != null ? body.get("memo") : null;
        return ResponseEntity.ok(attendanceService.markDelivered(checkinId, admin.getId(), memo));
    }

    // ===== 뽑기 관리 =====

    @PostMapping(value = "/gacha/prizes", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<GachaPrize> createGachaPrize(
            @RequestParam String name,
            @RequestParam(required = false) String description,
            @RequestParam int cashValue,
            @RequestParam int totalStock,
            @RequestParam String tier,
            @RequestParam(required = false, defaultValue = "1.00") String evMultiplier,
            @RequestParam(required = false, defaultValue = "0") int displayOrder,
            @RequestParam(required = false) Boolean guaranteed,
            @RequestParam(required = false) MultipartFile image) throws IOException {
        AdminCreatePrizeRequest req = new AdminCreatePrizeRequest();
        req.setName(name);
        req.setDescription(description);
        req.setCashValue(cashValue);
        req.setTotalStock(totalStock);
        req.setTier(com.vgc.entity.GachaPrizeTier.valueOf(tier));
        req.setEvMultiplier(new BigDecimal(evMultiplier));
        req.setDisplayOrder(displayOrder);
        req.setGuaranteed(guaranteed);
        GachaPrize prize = gachaService.createPrize(req);
        if (image != null && !image.isEmpty()) {
            gachaService.uploadAndSetPrizeImage(prize.getId(), image.getBytes(), image.getOriginalFilename());
        }
        return ResponseEntity.ok(prize);
    }

    @PutMapping(value = "/gacha/prizes/{id}", consumes = {MediaType.MULTIPART_FORM_DATA_VALUE, MediaType.APPLICATION_FORM_URLENCODED_VALUE})
    public ResponseEntity<GachaPrize> updateGachaPrize(
            @PathVariable Long id,
            @RequestParam(required = false) String name,
            @RequestParam(required = false) String description,
            @RequestParam(required = false) Integer cashValue,
            @RequestParam(required = false) Integer totalStock,
            @RequestParam(required = false) Integer remainingStock,
            @RequestParam(required = false) String tier,
            @RequestParam(required = false) String evMultiplier,
            @RequestParam(required = false) Boolean active,
            @RequestParam(required = false) Integer displayOrder,
            @RequestParam(required = false) Boolean guaranteed,
            @RequestParam(required = false) MultipartFile image) throws IOException {
        AdminUpdatePrizeRequest req = new AdminUpdatePrizeRequest();
        req.setName(name);
        req.setDescription(description);
        req.setCashValue(cashValue);
        req.setTotalStock(totalStock);
        req.setRemainingStock(remainingStock);
        if (tier != null) req.setTier(com.vgc.entity.GachaPrizeTier.valueOf(tier));
        if (evMultiplier != null) req.setEvMultiplier(new BigDecimal(evMultiplier));
        req.setActive(active);
        req.setDisplayOrder(displayOrder);
        req.setGuaranteed(guaranteed);
        GachaPrize prize = gachaService.updatePrize(id, req);
        if (image != null && !image.isEmpty()) {
            gachaService.uploadAndSetPrizeImage(id, image.getBytes(), image.getOriginalFilename());
        }
        return ResponseEntity.ok(prize);
    }

    @DeleteMapping("/gacha/prizes/{id}")
    public ResponseEntity<Void> deactivateGachaPrize(@PathVariable Long id) {
        gachaService.deactivatePrize(id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/gacha/prizes")
    public ResponseEntity<List<Map<String, Object>>> listAllGachaPrizes() {
        return ResponseEntity.ok(gachaService.listAllPrizes());
    }

    @GetMapping("/gacha/deliveries")
    public ResponseEntity<List<com.vgc.dto.AdminDeliveryDto>> listDeliveries(
            @RequestParam(defaultValue = "PENDING") String status) {
        com.vgc.entity.GachaDeliveryStatus deliveryStatus =
                com.vgc.entity.GachaDeliveryStatus.valueOf(status);
        return ResponseEntity.ok(gachaService.listDeliveries(deliveryStatus));
    }

    @PatchMapping("/gacha/deliveries/{drawId}/deliver")
    public ResponseEntity<com.vgc.dto.AdminDeliveryDto> markDelivered(
            @PathVariable Long drawId,
            @RequestBody(required = false) Map<String, String> body,
            Authentication authentication) {
        User admin = getAdminUser(authentication);
        String memo = body != null ? body.get("memo") : null;
        return ResponseEntity.ok(gachaService.markDelivered(drawId, admin.getId(), memo));
    }

    @GetMapping("/gacha/stats")
    public ResponseEntity<Map<String, Object>> gachaStats(
            @RequestParam String from, @RequestParam String to) {
        LocalDateTime fromDt = LocalDate.parse(from).atStartOfDay();
        LocalDateTime toDt = LocalDate.parse(to).atTime(23, 59, 59);
        return ResponseEntity.ok(gachaService.getStats(fromDt, toDt));
    }

    @GetMapping("/gacha/simulate")
    public ResponseEntity<Map<String, Object>> simulateEv(
            @RequestParam Long prizeId, @RequestParam java.math.BigDecimal ev) {
        return ResponseEntity.ok(gachaService.simulateEv(prizeId, ev));
    }

    @PostMapping("/gacha/secret-draw")
    public ResponseEntity<List<Map<String, Object>>> secretDraw(
            @RequestBody Map<String, Object> body, Authentication authentication) {
        getAdminUser(authentication);
        Long prizeId = ((Number) body.get("prizeId")).longValue();
        List<Long> candidateUserIds = ((List<?>) body.get("candidateUserIds")).stream()
                .map(o -> ((Number) o).longValue())
                .collect(java.util.stream.Collectors.toList());
        int count = body.containsKey("count") ? ((Number) body.get("count")).intValue() : 1;
        return ResponseEntity.ok(gachaService.secretDraw(null, prizeId, candidateUserIds, count));
    }

    // ========== 게시글 관리 ==========

    @GetMapping("/posts")
    public Map<String, Object> adminListPosts(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "30") int size,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String keyword,
            Authentication authentication) {
        getAdminUser(authentication);
        PageRequest pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt"));
        Page<com.vgc.entity.Post> posts;
        if (category != null && !category.isBlank()) {
            posts = postRepository.findByCategory(category, pageable);
        } else {
            posts = postRepository.findAll(pageable);
        }

        List<Map<String, Object>> items = new ArrayList<>();
        for (com.vgc.entity.Post p : posts.getContent()) {
            if (keyword != null && !keyword.isBlank()) {
                String kw = keyword.toLowerCase();
                boolean hit = (p.getTitle() != null && p.getTitle().toLowerCase().contains(kw))
                        || (p.getContent() != null && p.getContent().toLowerCase().contains(kw));
                if (!hit) continue;
            }
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", p.getId());
            m.put("title", p.getTitle());
            m.put("content", p.getContent());
            m.put("category", p.getCategory());
            m.put("imageUrl", p.getImageUrl());
            m.put("anonymous", p.isAnonymous());
            m.put("createdAt", p.getCreatedAt());
            m.put("authorId", p.getAuthor() != null ? p.getAuthor().getId() : null);
            m.put("authorNickname", p.getAuthor() != null ? p.getAuthor().getNickname() : null);
            m.put("authorName", p.getAuthor() != null ? p.getAuthor().getName() : null);
            items.add(m);
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("items", items);
        result.put("totalElements", posts.getTotalElements());
        result.put("totalPages", posts.getTotalPages());
        result.put("page", posts.getNumber());
        result.put("size", posts.getSize());
        return result;
    }

    @PutMapping("/posts/{id}")
    @Transactional
    public Map<String, String> adminUpdatePost(
            @PathVariable Long id,
            @RequestBody Map<String, Object> body,
            Authentication authentication) {
        getAdminUser(authentication);
        com.vgc.entity.Post post = postRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "게시글을 찾을 수 없습니다."));
        if (body.containsKey("title")) post.setTitle((String) body.get("title"));
        if (body.containsKey("content")) post.setContent((String) body.get("content"));
        if (body.containsKey("category")) post.setCategory((String) body.get("category"));
        if (body.containsKey("anonymous")) post.setAnonymous(Boolean.TRUE.equals(body.get("anonymous")));
        postRepository.save(post);
        return Map.of("status", "updated");
    }

    @DeleteMapping("/posts/{id}")
    public Map<String, String> adminDeletePost(@PathVariable Long id, Authentication authentication) {
        User admin = getAdminUser(authentication);
        postService.deletePost(id, admin);
        return Map.of("status", "deleted");
    }

    // ========== 댓글 관리 ==========

    @GetMapping("/posts/{postId}/comments")
    public List<Map<String, Object>> adminGetComments(
            @PathVariable Long postId, Authentication authentication) {
        getAdminUser(authentication);
        List<Comment> comments = commentRepository.findByPostIdOrderByCreatedAtDesc(postId);
        List<Map<String, Object>> result = new ArrayList<>();
        for (Comment c : comments) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", c.getId());
            m.put("content", c.getContent());
            m.put("authorName", c.getAuthorName());
            m.put("authorId", c.getAuthor() != null ? c.getAuthor().getId() : null);
            m.put("parentId", c.getParent() != null ? c.getParent().getId() : null);
            m.put("deleted", c.isDeleted());
            m.put("createdAt", c.getCreatedAt());
            m.put("updatedAt", c.getUpdatedAt());
            result.add(m);
        }
        return result;
    }

    @PostMapping("/posts/{postId}/comments")
    public Map<String, Object> adminAddComment(
            @PathVariable Long postId,
            @RequestBody Map<String, Object> body,
            Authentication authentication) {
        User admin = getAdminUser(authentication);
        CommentRequest request = new CommentRequest();
        request.setContent((String) body.get("content"));
        if (body.get("parentId") != null) {
            request.setParentId(((Number) body.get("parentId")).longValue());
        }
        Comment saved = commentService.addComment(postId, request, admin);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", saved.getId());
        m.put("content", saved.getContent());
        m.put("authorName", saved.getAuthorName());
        m.put("parentId", saved.getParent() != null ? saved.getParent().getId() : null);
        m.put("deleted", saved.isDeleted());
        m.put("createdAt", saved.getCreatedAt());
        return m;
    }

    @PutMapping("/posts/{postId}/comments/{commentId}")
    public Map<String, Object> adminUpdateComment(
            @PathVariable Long postId,
            @PathVariable Long commentId,
            @RequestBody Map<String, String> body,
            Authentication authentication) {
        User admin = getAdminUser(authentication);
        Comment updated = commentService.updateComment(commentId, body.get("content"), admin);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", updated.getId());
        m.put("content", updated.getContent());
        m.put("authorName", updated.getAuthorName());
        m.put("deleted", updated.isDeleted());
        m.put("updatedAt", updated.getUpdatedAt());
        return m;
    }

    @DeleteMapping("/posts/{postId}/comments/{commentId}")
    public Map<String, String> adminDeleteComment(
            @PathVariable Long postId,
            @PathVariable Long commentId,
            Authentication authentication) {
        User admin = getAdminUser(authentication);
        commentService.deleteComment(commentId, admin);
        return Map.of("status", "deleted");
    }

    // ========== 좋아요 관리 ==========

    @PostMapping("/posts/{postId}/like")
    @Transactional
    public Map<String, Object> adminToggleLike(
            @PathVariable Long postId, Authentication authentication) {
        User admin = getAdminUser(authentication);
        com.vgc.entity.Post post = postRepository.findById(postId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "게시글을 찾을 수 없습니다."));
        boolean alreadyLiked = postLikeRepository.existsByUserIdAndPostId(admin.getId(), postId);
        if (alreadyLiked) {
            postLikeRepository.deleteByUserIdAndPostId(admin.getId(), postId);
            post.setLikeCount(Math.max(0, post.getLikeCount() - 1));
        } else {
            PostLike like = new PostLike();
            like.setUser(admin);
            like.setPost(post);
            postLikeRepository.save(like);
            post.setLikeCount(post.getLikeCount() + 1);
        }
        postRepository.save(post);
        return Map.of("liked", !alreadyLiked, "likeCount", post.getLikeCount());
    }

    @GetMapping("/posts/{postId}/like")
    public Map<String, Object> adminGetLikeStatus(
            @PathVariable Long postId, Authentication authentication) {
        User admin = getAdminUser(authentication);
        com.vgc.entity.Post post = postRepository.findById(postId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "게시글을 찾을 수 없습니다."));
        boolean liked = postLikeRepository.existsByUserIdAndPostId(admin.getId(), postId);
        return Map.of("liked", liked, "likeCount", post.getLikeCount());
    }

    // ========== 가입 설정 ==========

    @GetMapping("/settings/registration-open")
    public Map<String, Boolean> getRegistrationOpen(Authentication authentication) {
        getAdminUser(authentication);
        return Map.of("open", systemSettingService.isRegistrationOpen());
    }

    @PutMapping("/settings/registration-open")
    public Map<String, Boolean> setRegistrationOpen(@RequestBody Map<String, Object> body,
                                                     Authentication authentication) {
        getAdminUser(authentication);
        Object openVal = body.get("open");
        boolean open = openVal instanceof Boolean b ? b : Boolean.parseBoolean(String.valueOf(openVal));
        return Map.of("open", systemSettingService.setRegistrationOpen(open));
    }

    // ========== 생일 관리 ==========

    @GetMapping("/birthdays/upcoming")
    public ResponseEntity<List<Map<String, Object>>> getUpcomingBirthdays(Authentication authentication) {
        User admin = getAdminUser(authentication);
        LocalDate today = AppTime.todayKst();
        List<User> usersWithBirthday = userRepository.findAllWithBirthday();
        List<Map<String, Object>> result = new ArrayList<>();

        for (User u : usersWithBirthday) {
            Integer month = u.getBirthMonth();
            Integer day = u.getBirthDay();
            if (month == null || day == null) continue;

            LocalDate thisYearBirthday = BirthMonthDay.nextOccurrence(month, day, today);
            long daysUntil = java.time.temporal.ChronoUnit.DAYS.between(today, thisYearBirthday);
            if (daysUntil < 0 || daysUntil > 7) continue;

            int birthYear = thisYearBirthday.getYear();
            if (birthdayAcknowledgementRepository.existsByAdminUserIdAndTargetUserIdAndBirthYear(
                    admin.getId(), u.getId(), birthYear)) continue;

            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("userId", u.getId());
            entry.put("name", u.getName());
            entry.put("nickname", u.getNickname());
            entry.put("birthMonth", month);
            entry.put("birthDay", day);
            entry.put("daysUntil", daysUntil);
            result.add(entry);
        }

        result.sort(java.util.Comparator.comparingLong(m -> (long) m.get("daysUntil")));
        return ResponseEntity.ok(result);
    }

    @PostMapping("/birthdays/{targetUserId}/acknowledge")
    public ResponseEntity<Void> acknowledgeBirthday(@PathVariable Long targetUserId,
                                                     Authentication authentication) {
        User admin = getAdminUser(authentication);
        User target = userRepository.findById(targetUserId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "유저를 찾을 수 없습니다."));

        Integer month = target.getBirthMonth();
        Integer day = target.getBirthDay();
        if (month == null || day == null) return ResponseEntity.badRequest().build();

        LocalDate today = AppTime.todayKst();
        LocalDate thisYearBirthday = BirthMonthDay.nextOccurrence(month, day, today);
        int birthYear = thisYearBirthday.getYear();

        if (!birthdayAcknowledgementRepository.existsByAdminUserIdAndTargetUserIdAndBirthYear(
                admin.getId(), target.getId(), birthYear)) {
            com.vgc.entity.BirthdayAcknowledgement ack = new com.vgc.entity.BirthdayAcknowledgement();
            ack.setAdminUser(admin);
            ack.setTargetUser(target);
            ack.setBirthYear(birthYear);
            birthdayAcknowledgementRepository.save(ack);
        }
        return ResponseEntity.ok().build();
    }

    // ========== 설문 배송 관리 ==========

    @GetMapping("/survey-deliveries")
    public ResponseEntity<List<com.vgc.dto.AdminSurveyDeliveryDto>> listSurveyDeliveries(
            @RequestParam(required = false) Long surveyId,
            @RequestParam(defaultValue = "PENDING") String status,
            Authentication authentication) {
        getAdminUser(authentication);
        com.vgc.entity.SurveyDeliveryStatus deliveryStatus =
                com.vgc.entity.SurveyDeliveryStatus.valueOf(status);
        return ResponseEntity.ok(surveyDeliveryService.list(surveyId, deliveryStatus));
    }

    @PatchMapping("/survey-deliveries/{id}")
    public ResponseEntity<com.vgc.dto.AdminSurveyDeliveryDto> updateSurveyDelivery(
            @PathVariable Long id,
            @RequestBody(required = false) Map<String, String> body,
            Authentication authentication) {
        User admin = getAdminUser(authentication);
        String status = body != null ? body.get("status") : null;
        String trackingNumber = body != null ? body.get("trackingNumber") : null;
        String memo = body != null ? body.get("memo") : null;
        return ResponseEntity.ok(surveyDeliveryService.update(id, admin.getId(), status, trackingNumber, memo));
    }
}
