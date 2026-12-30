package com.camgong.groupbuy;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import com.camgong.member.Member;

/** 시간은 DB 기본값·@CreatedDate 없이 서비스가 Instant.now(clock)으로 넣는다. 상태 전이 메서드는 US3에서 추가. */
@Entity
@Table(name = "group_buy")
public class GroupBuy {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "organizer_id")
    private Long organizerId;

    /** 조회 전용(003). 같은 컬럼의 읽기 전용 연관관계라 쓰기 경로에서는 접근하지 않는다. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "organizer_id", insertable = false, updatable = false)
    private Member organizer;

    private String title;

    private String description;

    @Column(name = "item_name")
    private String itemName;

    @Column(name = "unit_price")
    private int unitPrice;

    @Column(name = "total_quantity")
    private int totalQuantity;

    @Column(name = "secured_quantity")
    private int securedQuantity;

    private Instant deadline;

    @Enumerated(EnumType.STRING)
    private GroupBuyCategory category;

    @Column(name = "item_url")
    private String itemUrl;

    @Column(name = "open_chat_url")
    private String openChatUrl;

    @Column(name = "pickup_place")
    private String pickupPlace;

    @Enumerated(EnumType.STRING)
    private GroupBuyStatus status;

    @Version
    private long version;

    @Column(name = "created_at")
    private Instant createdAt;

    @Column(name = "updated_at")
    private Instant updatedAt;

    /** 끝난 시각(012): COMPLETED·FAILED·CANCELLED 로 바뀐 순간, 또는 끝나기 전에 REMOVED 로 내린 순간(015, 이미 있으면 그대로). 보관 기간(1년)을 여기서 센다. 끝나지 않았으면 null. */
    @Column(name = "ended_at")
    private Instant endedAt;

    /** 개설자의 학교(009). 개설 때 복사하고 바뀌지 않는다. */
    private String school;

    protected GroupBuy() {
    }

    /** 새 공구는 항상 OPEN. 확보 수량은 개설자 수량으로 시작한다. */
    public GroupBuy(Long organizerId, String title, String description, String itemName, int unitPrice,
            int totalQuantity, int securedQuantity, Instant deadline, GroupBuyCategory category,
            String itemUrl, String openChatUrl, String pickupPlace, String school, Instant now) {
        this.organizerId = organizerId;
        this.school = school;
        this.title = title;
        this.description = description;
        this.itemName = itemName;
        this.unitPrice = unitPrice;
        this.totalQuantity = totalQuantity;
        this.securedQuantity = securedQuantity;
        this.deadline = deadline;
        this.category = category;
        this.itemUrl = itemUrl;
        this.openChatUrl = openChatUrl;
        this.pickupPlace = pickupPlace;
        this.status = GroupBuyStatus.OPEN;
        this.createdAt = now;
        this.updatedAt = now;
    }

    /** 수정·취소 허용 조건: OPEN 이고 마감 전(FR-015). */
    public boolean isModifiable(Instant now) {
        return status == GroupBuyStatus.OPEN && deadline.isAfter(now);
    }

    /**
     * 확보 수량이 총 수량에 닿으면 COMPLETED 로 바꾼다. 모집 완료 판정은 이 메서드 하나만 한다.
     * 이미 COMPLETED 이거나 아직 덜 찼으면 변화 없음.
     *
     * @return 이번 호출로 COMPLETED 가 되었으면 true
     */
    public boolean completeIfFull(Instant now) {
        if (status == GroupBuyStatus.OPEN && securedQuantity == totalQuantity) {
            status = GroupBuyStatus.COMPLETED;
            endedAt = now;
            return true;
        }
        return false;
    }

    /** 게이트가 락 안에서 검증한 뒤 확보 수량을 바꾼다(참여 +, 취소 −). 검증은 호출자 몫. */
    public void reserve(int delta, Instant now) {
        this.securedQuantity += delta;
        this.updatedAt = now;
    }

    /**
     * 마감 확정: OPEN 이고 아직 덜 찼을 때만 FAILED 로 간다(불변식 I7, I10). FAILED 는 종료 상태다.
     * 마감 시각 판정은 선점 쿼리의 몫이고(락을 잡은 뒤 다시 확인), 여기서는 상태 전이의 가드만 둔다.
     */
    public void fail(Instant now) {
        if (status != GroupBuyStatus.OPEN) {
            throw new IllegalStateException("OPEN 이 아닌 공구는 모집 실패로 확정할 수 없다: " + status);
        }
        if (securedQuantity >= totalQuantity) {
            throw new IllegalStateException("가득 찬 공구는 모집 실패가 될 수 없다");
        }
        status = GroupBuyStatus.FAILED;
        updatedAt = now;
        endedAt = now;
    }

    /** OPEN 에서만 CANCELLED 로 간다. 행은 지우지 않는다. */
    public void cancel(Instant now) {
        if (status != GroupBuyStatus.OPEN) {
            throw new IllegalStateException("OPEN 이 아닌 공구는 취소할 수 없다: " + status);
        }
        status = GroupBuyStatus.CANCELLED;
        updatedAt = now;
        endedAt = now;
    }

    /** 운영자 내리기(015): 어느 상태에서나 REMOVED 로 간다. 끝난 날은 비어 있을 때만 채운다(이미 끝난 공구는 그날 그대로). */
    public void remove(Instant now) {
        status = GroupBuyStatus.REMOVED;
        updatedAt = now;
        if (endedAt == null) {
            endedAt = now;
        }
    }

    /** 개설자·생성 시각·상태는 바꾸지 않는다. 호출자가 락 안에서 검증한 값만 넘긴다. */
    public void update(String title, String description, String itemName, int unitPrice, int totalQuantity,
            int securedQuantity, Instant deadline, GroupBuyCategory category, String itemUrl, String openChatUrl,
            String pickupPlace, Instant now) {
        this.title = title;
        this.description = description;
        this.itemName = itemName;
        this.unitPrice = unitPrice;
        this.totalQuantity = totalQuantity;
        this.securedQuantity = securedQuantity;
        this.deadline = deadline;
        this.category = category;
        this.itemUrl = itemUrl;
        this.openChatUrl = openChatUrl;
        this.pickupPlace = pickupPlace;
        this.updatedAt = now;
    }

    public Long getId() {
        return id;
    }

    /** 조회 전용(003). 쓰기 경로에서는 부르지 않는다. */
    public Member getOrganizer() {
        return organizer;
    }

    public Long getOrganizerId() {
        return organizerId;
    }

    public String getTitle() {
        return title;
    }

    public String getDescription() {
        return description;
    }

    public String getItemName() {
        return itemName;
    }

    public int getUnitPrice() {
        return unitPrice;
    }

    public int getTotalQuantity() {
        return totalQuantity;
    }

    public int getSecuredQuantity() {
        return securedQuantity;
    }

    public Instant getDeadline() {
        return deadline;
    }

    public GroupBuyCategory getCategory() {
        return category;
    }

    public String getPickupPlace() {
        return pickupPlace;
    }

    public String getItemUrl() {
        return itemUrl;
    }

    public String getOpenChatUrl() {
        return openChatUrl;
    }

    public GroupBuyStatus getStatus() {
        return status;
    }

    public long getVersion() {
        return version;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public String getSchool() {
        return school;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
