package com.vgc.entity;

import com.vgc.util.AppTime;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "users", indexes = {
    @Index(name = "idx_users_party", columnList = "party_id"),
    @Index(name = "idx_users_total_drops", columnList = "total_drops DESC")
})
// 변경된 컬럼만 UPDATE: 오래 들고 있던 엔티티 save 가 원자적 물방울 증감(total_drops/earned_drops)을 덮어쓰지 않게 한다.
@org.hibernate.annotations.DynamicUpdate
public class User {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private String email;

    @Column(nullable = false)
    private String password;

    @Column(nullable = false, unique = true)
    private String nickname;

    private String name;

    @Column(columnDefinition = "enum('USER','ADMIN')")
    private String role = "USER";

    // --- 그린 포레스트 신규 필드 ---

    @Enumerated(EnumType.STRING)
    @Column(name = "plant_type")
    private PlantType plantType;

    @Column(name = "plant_name", length = 50)
    private String plantName;

    @Column(name = "plant_locked", nullable = false)
    private boolean plantLocked = false;

    @Enumerated(EnumType.STRING)
    @Column(name = "job_class")
    private JobClass jobClass;

    @Enumerated(EnumType.STRING)
    private Element element;

    @Enumerated(EnumType.STRING)
    private Difficulty difficulty;

    @Column(name = "exp_multiplier", precision = 3, scale = 2)
    private BigDecimal expMultiplier = new BigDecimal("1.00");

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "party_id")
    private Party party;

    @Column(name = "total_drops", nullable = false)
    private int totalDrops = 0;

    @Column(name = "earned_drops", nullable = false)
    private int earnedDrops = 0;

    @Column(name = "birth_month")
    private Integer birthMonth;

    @Column(name = "birth_day")
    private Integer birthDay;

    @Column(name = "zipcode", length = 10)
    private String zipcode;

    @Column(name = "address_main", length = 200)
    private String addressMain;

    @Column(name = "address_detail", length = 200)
    private String addressDetail;

    @Column(name = "phone", length = 20)
    private String phone;

    // --- 기존 필드 ---

    private LocalDateTime createdAt;

    @Column(name = "password_changed_at")
    private LocalDateTime passwordChangedAt;

    @PrePersist
    protected void onCreate() {
        this.createdAt = AppTime.nowUtc();
    }

    // Getters and setters
    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public String getPassword() { return password; }
    public void setPassword(String password) { this.password = password; }
    public String getNickname() { return nickname; }
    public void setNickname(String nickname) { this.nickname = nickname; }
    public String getName() { return name != null ? name : nickname; }
    public void setName(String name) { this.name = name; }
    public String getRole() { return role; }
    public void setRole(String role) { this.role = role; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getPasswordChangedAt() { return passwordChangedAt; }
    public void setPasswordChangedAt(LocalDateTime passwordChangedAt) { this.passwordChangedAt = passwordChangedAt; }

    public PlantType getPlantType() { return plantType; }
    public void setPlantType(PlantType plantType) { this.plantType = plantType; }
    public String getPlantName() { return plantName; }
    public void setPlantName(String plantName) { this.plantName = plantName; }
    public JobClass getJobClass() { return jobClass; }
    public void setJobClass(JobClass jobClass) { this.jobClass = jobClass; }
    public Element getElement() { return element; }
    public void setElement(Element element) { this.element = element; }
    public Difficulty getDifficulty() { return difficulty; }
    public void setDifficulty(Difficulty difficulty) { this.difficulty = difficulty; }
    public BigDecimal getExpMultiplier() { return expMultiplier; }
    public void setExpMultiplier(BigDecimal expMultiplier) { this.expMultiplier = expMultiplier; }
    public Party getParty() { return party; }
    public void setParty(Party party) { this.party = party; }
    public int getTotalDrops() { return totalDrops; }
    public void setTotalDrops(int totalDrops) { this.totalDrops = totalDrops; }
    public int getEarnedDrops() { return earnedDrops; }
    public void setEarnedDrops(int earnedDrops) { this.earnedDrops = earnedDrops; }
    public boolean isPlantLocked() { return plantLocked; }
    public void setPlantLocked(boolean plantLocked) { this.plantLocked = plantLocked; }
    public Integer getBirthMonth() { return birthMonth; }
    public void setBirthMonth(Integer birthMonth) { this.birthMonth = birthMonth; }
    public Integer getBirthDay() { return birthDay; }
    public void setBirthDay(Integer birthDay) { this.birthDay = birthDay; }
    public String getZipcode() { return zipcode; }
    public void setZipcode(String zipcode) { this.zipcode = zipcode; }
    public String getAddressMain() { return addressMain; }
    public void setAddressMain(String addressMain) { this.addressMain = addressMain; }
    public String getAddressDetail() { return addressDetail; }
    public void setAddressDetail(String addressDetail) { this.addressDetail = addressDetail; }
    public String getPhone() { return phone; }
    public void setPhone(String phone) { this.phone = phone; }
}
