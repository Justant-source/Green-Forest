package com.vgc.controller;

import com.vgc.entity.*;
import com.vgc.repository.DropTransactionRepository;
import com.vgc.repository.UserRepository;
import com.vgc.service.DropService;
import com.vgc.util.AppTime;
import com.vgc.util.BirthMonthDay;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/users")
public class UserController {

    private final UserRepository userRepository;
    private final DropTransactionRepository dropTransactionRepository;
    private final DropService dropService;
    private final PasswordEncoder passwordEncoder;

    public UserController(UserRepository userRepository,
                          DropTransactionRepository dropTransactionRepository,
                          DropService dropService,
                          PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.dropTransactionRepository = dropTransactionRepository;
        this.dropService = dropService;
        this.passwordEncoder = passwordEncoder;
    }

    @GetMapping("/search")
    public java.util.List<Map<String, Object>> searchUsers(@RequestParam String q) {
        if (q == null || q.trim().isEmpty()) return java.util.List.of();
        return userRepository.findByNameContainingIgnoreCase(q.trim()).stream()
                .limit(10)
                .map(u -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("id", u.getId());
                    m.put("name", u.getName());
                    m.put("nickname", u.getNickname());
                    return m;
                })
                .toList();
    }

    @GetMapping("/{id}")
    public Map<String, Object> getUser(@PathVariable Long id) {
        User user = userRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("유저를 찾을 수 없습니다."));
        return userToPublicMap(user);
    }

    @GetMapping("/me")
    public Map<String, Object> getMe(Authentication authentication) {
        User user = userRepository.findByEmail(authentication.getName())
                .orElseThrow(() -> new RuntimeException("User not found"));
        return userToMap(user);
    }

    @PutMapping("/me/profile")
    public Map<String, Object> updateMyProfile(@RequestBody Map<String, Object> body,
                                                Authentication authentication) {
        User user = userRepository.findByEmail(authentication.getName())
                .orElseThrow(() -> new RuntimeException("User not found"));

        if (body.containsKey("nickname")) {
            String newNickname = (String) body.get("nickname");
            if (!newNickname.equals(user.getNickname()) && userRepository.existsByNickname(newNickname)) {
                throw new RuntimeException("이미 사용 중인 닉네임입니다.");
            }
            user.setNickname(newNickname);
        }

        if (body.containsKey("plantName")) {
            user.setPlantName((String) body.get("plantName"));
        }

        if (body.containsKey("zipcode")) user.setZipcode((String) body.get("zipcode"));
        if (body.containsKey("addressMain")) user.setAddressMain((String) body.get("addressMain"));
        if (body.containsKey("addressDetail")) user.setAddressDetail((String) body.get("addressDetail"));
        if (body.containsKey("phone")) user.setPhone((String) body.get("phone"));

        if (body.containsKey("birthMonth") || body.containsKey("birthDay")) {
            Integer month = body.containsKey("birthMonth")
                    ? toInteger(body.get("birthMonth"))
                    : user.getBirthMonth();
            Integer day = body.containsKey("birthDay")
                    ? toInteger(body.get("birthDay"))
                    : user.getBirthDay();
            BirthMonthDay.requireValid(month, day);
            user.setBirthMonth(month);
            user.setBirthDay(day);
        }

        if (body.containsKey("plantType") && body.get("plantType") != null) {
            if (user.getPlantType() != null && user.isPlantLocked()) {
                throw new RuntimeException("식물은 이미 선택되어 변경할 수 없습니다. 관리자에게 문의하세요.");
            }
            PlantType plantType = PlantType.valueOf((String) body.get("plantType"));
            user.setPlantType(plantType);
            user.setPlantLocked(true);

            // 식물 → 직업군 자동 매핑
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

        userRepository.save(user);
        return userToMap(user);
    }

    @GetMapping("/me/drops")
    public Page<Map<String, Object>> getMyDropHistory(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            Authentication authentication) {
        User user = userRepository.findByEmail(authentication.getName())
                .orElseThrow(() -> new RuntimeException("User not found"));

        return dropTransactionRepository.findByUserIdOrderByCreatedAtDesc(user.getId(), PageRequest.of(page, size))
                .map(tx -> {
                    Map<String, Object> map = new LinkedHashMap<>();
                    map.put("id", tx.getId());
                    map.put("amount", tx.getAmount());
                    map.put("reasonType", tx.getReasonType().name());
                    map.put("reasonLabel", tx.getReasonType().getLabel());
                    map.put("reasonDetail", publicDetail(tx.getReasonDetail()));
                    map.put("createdAt", AppTime.isoUtc(tx.getCreatedAt()));
                    return map;
                });
    }

    private String publicDetail(String detail) {
        if (detail == null) return null;
        int sep = detail.indexOf('|');
        if (sep >= 0) return detail.substring(0, sep).trim();
        // 구버전 레코드: 기술 정보 패턴 제거
        return detail
                .replaceAll("\\s*\\(postId=\\d+\\)", "")
                .replaceAll("\\s*drawId=\\S+", "")
                .trim();
    }

    @PostMapping("/me/gift")
    public Map<String, String> giftDrops(@RequestBody Map<String, Object> body,
                                          Authentication authentication) {
        User sender = userRepository.findByEmail(authentication.getName())
                .orElseThrow(() -> new RuntimeException("User not found"));

        Object receiverRaw = body.get("receiverNickname");
        Object amountRaw = body.get("amount");
        if (!(receiverRaw instanceof String receiverNickname) || receiverNickname.isBlank()) {
            throw new RuntimeException("받는 유저를 입력해주세요.");
        }
        if (!(amountRaw instanceof Number amountNum)
                || amountNum.doubleValue() != Math.rint(amountNum.doubleValue())
                || Math.abs(amountNum.doubleValue()) > Integer.MAX_VALUE) {
            throw new RuntimeException("선물할 수량은 정수여야 합니다.");
        }
        int amount = amountNum.intValue();

        User receiver = userRepository.findByNickname(receiverNickname)
                .orElseThrow(() -> new RuntimeException("받는 유저를 찾을 수 없습니다."));

        dropService.giftDrops(sender, receiver, amount);
        return Map.of("status", "gifted", "newTotal", String.valueOf(sender.getTotalDrops()));
    }

    @PutMapping("/me/password")
    public Map<String, String> changePassword(@RequestBody Map<String, String> body,
                                               Authentication authentication) {
        User user = userRepository.findByEmail(authentication.getName())
                .orElseThrow(() -> new RuntimeException("User not found"));

        String currentPassword = body.get("currentPassword");
        String newPassword = body.get("newPassword");

        if (currentPassword == null || newPassword == null) {
            throw new RuntimeException("현재 비밀번호와 새 비밀번호를 모두 입력해주세요.");
        }

        if (!passwordEncoder.matches(currentPassword, user.getPassword())) {
            throw new RuntimeException("현재 비밀번호가 올바르지 않습니다.");
        }

        if (newPassword.length() < 4) {
            throw new RuntimeException("새 비밀번호는 4자 이상이어야 합니다.");
        }

        user.setPassword(passwordEncoder.encode(newPassword));
        user.setPasswordChangedAt(AppTime.nowUtc()); // UTC 벽시계
        userRepository.save(user);

        return Map.of("status", "changed");
    }

    private Map<String, Object> buildBaseMap(User user) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", user.getId());
        map.put("email", user.getEmail());
        map.put("nickname", user.getNickname());
        map.put("name", user.getName());
        map.put("role", user.getRole());
        map.put("plantType", user.getPlantType() != null ? user.getPlantType().name() : null);
        map.put("plantTypeLabel", user.getPlantType() != null ? user.getPlantType().getLabel() : null);
        map.put("plantName", user.getPlantName());
        map.put("plantLocked", user.isPlantLocked());
        map.put("jobClass", user.getJobClass() != null ? user.getJobClass().name() : null);
        map.put("jobClassLabel", user.getJobClass() != null ? user.getJobClass().getLabel() : null);
        map.put("jobClassLabelEn", user.getJobClass() != null ? user.getJobClass().getLabelEn() : null);
        map.put("element", user.getElement() != null ? user.getElement().name() : null);
        map.put("elementLabel", user.getElement() != null ? user.getElement().getLabel() : null);
        map.put("difficulty", user.getDifficulty() != null ? user.getDifficulty().name() : null);
        map.put("difficultyLabel", user.getDifficulty() != null ? user.getDifficulty().getLabel() : null);
        map.put("expMultiplier", user.getExpMultiplier());
        map.put("partyId", user.getParty() != null ? user.getParty().getId() : null);
        map.put("partyName", user.getParty() != null ? user.getParty().getName() : null);
        map.put("totalDrops", user.getTotalDrops());
        map.put("birthMonth", user.getBirthMonth());
        map.put("birthDay", user.getBirthDay());
        map.put("createdAt", AppTime.isoUtc(user.getCreatedAt()));
        return map;
    }

    private Integer toInteger(Object value) {
        if (value == null) return null;
        if (value instanceof Number n) return n.intValue();
        if (value instanceof String s && !s.isBlank()) return Integer.parseInt(s);
        return null;
    }

    /** 본인용 — 배송 정보(주소·전화) 포함. */
    private Map<String, Object> userToMap(User user) {
        Map<String, Object> map = buildBaseMap(user);
        map.put("zipcode", user.getZipcode());
        map.put("addressMain", user.getAddressMain());
        map.put("addressDetail", user.getAddressDetail());
        map.put("phone", user.getPhone());
        return map;
    }

    /** 공개용 — 타인 조회. 이메일(로그인 ID)·주소·전화·생일·role 등 개인정보 제외. */
    private Map<String, Object> userToPublicMap(User user) {
        Map<String, Object> full = buildBaseMap(user);
        Map<String, Object> map = new LinkedHashMap<>();
        for (String key : PUBLIC_FIELDS) {
            map.put(key, full.get(key));
        }
        return map;
    }

    private static final java.util.List<String> PUBLIC_FIELDS = java.util.List.of(
            "id", "nickname", "name",
            "plantType", "plantTypeLabel", "plantName",
            "jobClass", "jobClassLabel", "jobClassLabelEn",
            "element", "elementLabel", "difficulty", "difficultyLabel",
            "partyId", "partyName", "totalDrops", "createdAt");
}
