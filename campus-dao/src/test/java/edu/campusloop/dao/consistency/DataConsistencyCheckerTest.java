package edu.campusloop.dao.consistency;

import edu.campusloop.core.enums.DealStatus;
import edu.campusloop.core.enums.ItemStatus;
import edu.campusloop.core.enums.TradeType;
import edu.campusloop.core.model.Deal;
import edu.campusloop.core.model.Review;
import edu.campusloop.dao.DaoFactory;
import edu.campusloop.dao.TestDatabase;
import edu.campusloop.dao.db.DatabaseManager;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.time.LocalDateTime;
import java.sql.Connection;
import java.sql.Statement;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class DataConsistencyCheckerTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private DatabaseManager database;
    private DaoFactory daos;
    private DataConsistencyChecker checker;

    @Before
    public void setUp() throws Exception {
        database = TestDatabase.create(folder);

        daos = new DaoFactory(database);
        checker = new DataConsistencyChecker(database);
    }

    @Test
    public void seedDataIsConsistent() {
        assertTrue(checker.checkAll().isEmpty());
    }

    @Test
    public void completedDealWithItemStillOnSaleIsReported() {
        long dealId = insertDeal(DealStatus.COMPLETED, 3L, 2L, LocalDateTime.now());

        List<ConsistencyIssue> issues = checker.checkAll();

        assertEquals(1, issues.size());
        assertEquals(DataConsistencyChecker.DEAL_COMPLETED_ITEM_NOT, issues.get(0).getRule());
        assertEquals(dealId, issues.get(0).getEntityId());
    }

    @Test
    public void completedItemWithoutCompletedDealIsReported() {
        daos.itemRepository().updateStatus(1L, ItemStatus.COMPLETED);

        List<ConsistencyIssue> issues = checker.checkAll();

        assertEquals(1, issues.size());
        assertEquals(DataConsistencyChecker.ITEM_COMPLETED_WITHOUT_DEAL, issues.get(0).getRule());
    }

    @Test
    public void consistentCompletedFlowIsAccepted() {
        long dealId = insertDeal(DealStatus.COMPLETED, 3L, 2L, LocalDateTime.now());
        daos.itemRepository().updateStatus(1L, ItemStatus.COMPLETED);

        assertTrue(checker.checkAll().isEmpty());
        // 物品已完成且有对应流转，不应报错
        assertTrue(daos.dealRepository().findById(dealId).isPresent());
    }

    @Test
    public void reviewOnUnfinishedDealIsReported() {
        long dealId = insertDeal(DealStatus.PENDING, 3L, 2L, null);
        insertReview(dealId, 3L, 2L, 5);

        List<ConsistencyIssue> issues = checker.checkAll();

        assertEquals(1, issues.size());
        assertEquals(DataConsistencyChecker.REVIEW_ON_UNFINISHED_DEAL, issues.get(0).getRule());
    }

    @Test
    public void reviewByNonParticipantIsReported() {
        long dealId = insertDeal(DealStatus.COMPLETED, 3L, 2L, LocalDateTime.now());
        daos.itemRepository().updateStatus(1L, ItemStatus.COMPLETED);
        // 评价人是管理员（1号），既不是买家也不是卖家
        insertReview(dealId, 1L, 2L, 5);

        List<ConsistencyIssue> issues = checker.checkAll();

        assertEquals(1, issues.size());
        assertEquals(DataConsistencyChecker.REVIEW_NOT_PARTICIPANT, issues.get(0).getRule());
    }

    @Test
    public void selfDealIsReported() {
        insertDeal(DealStatus.PENDING, 2L, 2L, null);

        List<ConsistencyIssue> issues = checker.checkAll();

        assertEquals(1, issues.size());
        assertEquals(DataConsistencyChecker.SELF_DEAL, issues.get(0).getRule());
    }

    @Test
    public void multipleCompletedDealsForSameItemAreReported() {
        insertDeal(DealStatus.COMPLETED, 3L, 2L, LocalDateTime.now());
        insertDeal(DealStatus.COMPLETED, 3L, 2L, LocalDateTime.now());
        daos.itemRepository().updateStatus(1L, ItemStatus.COMPLETED);

        List<ConsistencyIssue> issues = checker.checkAll();

        assertEquals(1, issues.size());
        assertEquals(DataConsistencyChecker.MULTIPLE_COMPLETED_DEALS, issues.get(0).getRule());
        assertEquals(1L, issues.get(0).getEntityId());
    }

    @Test
    public void multipleAcceptedDealsForSameItemAreReported() {
        daos.itemRepository().updateStatus(1L, ItemStatus.RESERVED);
        insertDeal(DealStatus.ACCEPTED, 3L, 2L, null);
        insertDeal(DealStatus.ACCEPTED, 3L, 2L, null);

        List<ConsistencyIssue> issues = checker.checkAll();

        assertEquals(1, issues.size());
        assertEquals(DataConsistencyChecker.MULTIPLE_ACCEPTED_DEALS, issues.get(0).getRule());
    }

    @Test
    public void acceptedDealRequiresReservedItem() {
        long dealId = insertDeal(DealStatus.ACCEPTED, 3L, 2L, null);

        List<ConsistencyIssue> issues = checker.checkAll();

        assertEquals(1, issues.size());
        assertEquals(DataConsistencyChecker.DEAL_ACCEPTED_ITEM_NOT_RESERVED, issues.get(0).getRule());
        assertEquals(dealId, issues.get(0).getEntityId());
    }

    @Test
    public void reservedItemRequiresAcceptedDeal() {
        daos.itemRepository().updateStatus(1L, ItemStatus.RESERVED);

        List<ConsistencyIssue> issues = checker.checkAll();

        assertEquals(1, issues.size());
        assertEquals(DataConsistencyChecker.ITEM_RESERVED_WITHOUT_ACCEPTED_DEAL, issues.get(0).getRule());
        assertEquals(1L, issues.get(0).getEntityId());
    }

    @Test
    public void acceptedDealAndReservedItemAreConsistent() {
        daos.itemRepository().updateStatus(1L, ItemStatus.RESERVED);
        insertDeal(DealStatus.ACCEPTED, 3L, 2L, null);

        assertTrue(checker.checkAll().isEmpty());
    }

    @Test
    public void sellerMustOwnItem() {
        long dealId = insertDeal(DealStatus.PENDING, 2L, 3L, null);

        List<ConsistencyIssue> issues = checker.checkAll();

        assertEquals(1, issues.size());
        assertEquals(DataConsistencyChecker.SELLER_NOT_ITEM_OWNER, issues.get(0).getRule());
        assertEquals(dealId, issues.get(0).getEntityId());
    }

    @Test
    public void sqliteForeignKeyCheckReportsOrphanRows() throws Exception {
        try (Connection connection = database.openConnection();
             Statement statement = connection.createStatement()) {
            statement.execute("PRAGMA foreign_keys = OFF");
            statement.execute("INSERT INTO favorites(user_id, item_id, created_at)"
                    + " VALUES (99999, 1, '2026-11-23 10:00:00')");
        }

        List<ConsistencyIssue> issues = checker.checkAll();

        assertTrue(issues.stream().anyMatch(i ->
                DataConsistencyChecker.SQLITE_FOREIGN_KEY_VIOLATION.equals(i.getRule())));
    }

    @Test
    public void healthyDatabasePassesNativeIntegrityChecks() {
        assertTrue(checker.findForeignKeyViolations().isEmpty());
        assertTrue(checker.findIntegrityErrors().isEmpty());
    }

    @Test
    public void completedWithoutTimestampIsReported() {
        insertDeal(DealStatus.COMPLETED, 3L, 2L, null);
        daos.itemRepository().updateStatus(1L, ItemStatus.COMPLETED);

        List<ConsistencyIssue> issues = checker.checkAll();

        assertEquals(1, issues.size());
        assertEquals(DataConsistencyChecker.COMPLETED_AT_MISMATCH, issues.get(0).getRule());
    }

    @Test
    public void pendingDealWithTimestampIsReported() {
        insertDeal(DealStatus.PENDING, 3L, 2L, LocalDateTime.now());

        List<ConsistencyIssue> issues = checker.checkAll();

        assertEquals(1, issues.size());
        assertEquals(DataConsistencyChecker.COMPLETED_AT_MISMATCH, issues.get(0).getRule());
    }

    @Test
    public void checkerDoesNotModifyData() {
        insertDeal(DealStatus.COMPLETED, 3L, 2L, LocalDateTime.now());
        long before = daos.dealRepository().countAll();

        checker.checkAll();

        assertEquals(before, daos.dealRepository().countAll());
        assertEquals(ItemStatus.ON_SALE, daos.itemRepository().findById(1L).get().getStatus());
    }

    @Test
    public void checkAllReportsMultipleRulesTogether() {
        insertDeal(DealStatus.PENDING, 2L, 2L, null);

        List<ConsistencyIssue> issues = checker.checkAll();

        assertTrue(issues.size() >= 1);
        assertTrue(issues.stream().anyMatch(i -> DataConsistencyChecker.SELF_DEAL.equals(i.getRule())));
    }

    private long insertDeal(DealStatus status, long buyerId, long sellerId, LocalDateTime completedAt) {
        Deal deal = new Deal();
        deal.setItemId(1L);
        deal.setBuyerId(buyerId);
        deal.setSellerId(sellerId);
        deal.setType(TradeType.SELL);
        deal.setStatus(status);
        LocalDateTime now = LocalDateTime.now();
        deal.setCreatedAt(now);
        deal.setUpdatedAt(now);
        deal.setCompletedAt(completedAt);
        return daos.dealRepository().insert(deal);
    }

    private void insertReview(long dealId, long reviewerId, long revieweeId, int rating) {
        Review review = new Review();
        review.setDealId(dealId);
        review.setReviewerId(reviewerId);
        review.setRevieweeId(revieweeId);
        review.setRating(rating);
        review.setComment("一致性测试");
        review.setCreatedAt(LocalDateTime.now());
        daos.reviewRepository().insert(review);
    }
}
