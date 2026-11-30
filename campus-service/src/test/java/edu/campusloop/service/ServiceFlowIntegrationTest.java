package edu.campusloop.service;

import edu.campusloop.core.enums.DealStatus;
import edu.campusloop.core.enums.ItemCondition;
import edu.campusloop.core.enums.ItemStatus;
import edu.campusloop.core.enums.TradeType;
import edu.campusloop.core.exception.BusinessRuleException;
import edu.campusloop.core.model.Category;
import edu.campusloop.core.model.Item;
import edu.campusloop.core.model.StatsReport;
import edu.campusloop.core.model.User;
import edu.campusloop.core.service.AdminService;
import edu.campusloop.core.service.AuthService;
import edu.campusloop.core.service.DealService;
import edu.campusloop.core.service.ItemService;
import edu.campusloop.core.service.ReviewService;
import edu.campusloop.core.service.StatsService;
import edu.campusloop.dao.DaoFactory;
import edu.campusloop.dao.consistency.DataConsistencyChecker;
import edu.campusloop.dao.db.DatabaseManager;
import edu.campusloop.dao.db.SchemaInitializer;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.ClassRule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class ServiceFlowIntegrationTest {

    @ClassRule
    public static TemporaryFolder folder = new TemporaryFolder();

    private static DatabaseManager database;

    private DaoFactory daos;
    private AuthService authService;
    private ItemService itemService;
    private DealService dealService;
    private ReviewService reviewService;
    private StatsService statsService;
    private AdminService adminService;

    @BeforeClass
    public static void initializeDatabase() throws Exception {
        Path databaseFile = folder.newFolder("database").toPath().resolve("campus.db");
        database = DatabaseManager.initialize(databaseFile);
        SchemaInitializer.initialize(database);
    }

    @Before
    public void setUp() {
        resetDatabase();
        daos = new DaoFactory(database);
        TransactionRunner transactions = work ->
                database.inTransaction(connection -> {
                    work.run();
                    return null;
                });
        ServiceFactory services = new ServiceFactory(
                daos.userRepository(),
                daos.categoryRepository(),
                daos.itemRepository(),
                daos.favoriteRepository(),
                daos.dealRepository(),
                daos.reviewRepository(),
                daos.operationLogRepository(),
                daos.carbonFactorRepository(),
                transactions);
        authService = services.authService();
        itemService = services.itemService();
        dealService = services.dealService();
        reviewService = services.reviewService();
        statsService = services.statsService();
        adminService = services.adminService();
    }

    private static void resetDatabase() {
        database.execute("DROP TRIGGER IF EXISTS fail_operation_audit");
        database.execute("DROP TRIGGER IF EXISTS fail_admin_item_update");
        database.execute("DELETE FROM reviews");
        database.execute("DELETE FROM deals");
        database.execute("DELETE FROM favorites");
        database.execute("DELETE FROM operation_logs");
        database.execute("DELETE FROM items");
        database.execute("DELETE FROM carbon_factors");
        database.execute("DELETE FROM categories");
        database.execute("DELETE FROM users");
        SchemaInitializer.initialize(database);
    }

    @Test
    public void completeFlowPersistsStateCreditAndStatistics() {
        FlowContext flow = createPendingFlow("complete");
        dealService.accept(flow.dealId, flow.seller.getId());
        dealService.complete(flow.dealId, flow.seller.getId());
        reviewService.submit(flow.dealId, flow.buyer.getId(), 4, "交易顺利");

        assertEquals(ItemStatus.COMPLETED, itemService.detail(flow.itemId).getStatus());
        assertEquals(DealStatus.COMPLETED, dealService.myDeals(flow.buyer.getId()).get(0).getStatus());
        assertEquals(1, reviewService.reviewsOf(flow.seller.getId()).size());
        assertEquals(80.0, daos.userRepository().findById(flow.seller.getId()).get().getCreditScore(), 0.001);

        StatsReport report = statsService.generate(flow.buyer.getId());
        assertTrue(report.getTotalDeals() >= 1);
        assertTrue(report.getCompletedDeals() >= 1);
        assertTrue(adminService.listUsers().stream()
                .anyMatch(user -> user.getUsername().equals(flow.seller.getUsername())));
    }

    @Test
    public void createIntentRollsBackWhenAuditInsertFails() {
        User seller = authService.register("intent_seller", "Secret123", "意向卖家");
        User buyer = authService.register("intent_buyer", "Secret123", "意向买家");
        long itemId = publishItem(seller, "意向回滚测试物品");
        failAuditFor("发起流转");

        assertThrows(RuntimeException.class,
                () -> dealService.createIntent(itemId, buyer.getId(), "触发审计失败"));

        assertTrue(daos.dealRepository().findByItem(itemId).isEmpty());
        assertEquals(ItemStatus.ON_SALE, itemService.detail(itemId).getStatus());
    }

    @Test
    public void acceptRollsBackDealAndItemWhenAuditInsertFails() {
        FlowContext flow = createPendingFlow("accept");
        failAuditFor("接受流转");

        assertThrows(RuntimeException.class,
                () -> dealService.accept(flow.dealId, flow.seller.getId()));

        assertEquals(DealStatus.PENDING,
                daos.dealRepository().findById(flow.dealId).get().getStatus());
        assertEquals(ItemStatus.ON_SALE, itemService.detail(flow.itemId).getStatus());
    }

    @Test
    public void completeRollsBackDealAndItemWhenAuditInsertFails() {
        FlowContext flow = createPendingFlow("complete_rb");
        dealService.accept(flow.dealId, flow.seller.getId());
        failAuditFor("完成流转");

        assertThrows(RuntimeException.class,
                () -> dealService.complete(flow.dealId, flow.seller.getId()));

        assertEquals(DealStatus.ACCEPTED,
                daos.dealRepository().findById(flow.dealId).get().getStatus());
        assertEquals(ItemStatus.RESERVED, itemService.detail(flow.itemId).getStatus());
    }

    @Test
    public void reviewRollsBackReviewAndCreditWhenAuditInsertFails() {
        FlowContext flow = createPendingFlow("review");
        dealService.accept(flow.dealId, flow.seller.getId());
        dealService.complete(flow.dealId, flow.seller.getId());
        double originalCredit = daos.userRepository().findById(flow.seller.getId()).get().getCreditScore();
        failAuditFor("提交评价");

        assertThrows(RuntimeException.class,
                () -> reviewService.submit(flow.dealId, flow.buyer.getId(), 1, "触发审计失败"));

        assertTrue(daos.reviewRepository().findByDeal(flow.dealId).isEmpty());
        assertEquals(originalCredit,
                daos.userRepository().findById(flow.seller.getId()).get().getCreditScore(), 0.001);
    }

    @Test
    public void adminTakeDownCancelsAcceptedDealAndKeepsDataConsistent() {
        FlowContext flow = createPendingFlow("admin_remove");
        dealService.accept(flow.dealId, flow.seller.getId());
        long adminId = daos.userRepository().findByUsername("admin").get().getId();

        adminService.takeDownItem(adminId, flow.itemId, "违规物品");

        assertEquals(ItemStatus.OFF_SHELF, daos.itemRepository().findById(flow.itemId).get().getStatus());
        assertEquals(DealStatus.CANCELLED, daos.dealRepository().findById(flow.dealId).get().getStatus());
        assertTrue(new DataConsistencyChecker(database).checkAll().isEmpty());
    }

    @Test
    public void adminTakeDownRollsBackDealWhenItemUpdateFails() {
        FlowContext flow = createPendingFlow("admin_rb");
        dealService.accept(flow.dealId, flow.seller.getId());
        long adminId = daos.userRepository().findByUsername("admin").get().getId();
        database.execute("CREATE TRIGGER fail_admin_item_update BEFORE UPDATE OF status ON items "
                + "WHEN NEW.status = 'OFF_SHELF' BEGIN SELECT RAISE(ABORT, 'forced failure'); END");

        assertThrows(RuntimeException.class, () -> adminService.takeDownItem(adminId, flow.itemId, "违规物品"));

        assertEquals(ItemStatus.RESERVED, daos.itemRepository().findById(flow.itemId).get().getStatus());
        assertEquals(DealStatus.ACCEPTED, daos.dealRepository().findById(flow.dealId).get().getStatus());
        assertTrue(new DataConsistencyChecker(database).checkAll().isEmpty());
    }

    @Test
    public void nonAdminCannotTakeDownReservedItem() {
        FlowContext flow = createPendingFlow("admin_denied");
        dealService.accept(flow.dealId, flow.seller.getId());

        assertThrows(BusinessRuleException.class,
                () -> adminService.takeDownItem(flow.buyer.getId(), flow.itemId, "违规物品"));

        assertEquals(ItemStatus.RESERVED, daos.itemRepository().findById(flow.itemId).get().getStatus());
        assertEquals(DealStatus.ACCEPTED, daos.dealRepository().findById(flow.dealId).get().getStatus());
    }

    @Test
    public void adminCannotTakeDownCompletedItem() {
        FlowContext flow = createPendingFlow("admin_done");
        dealService.accept(flow.dealId, flow.seller.getId());
        dealService.complete(flow.dealId, flow.seller.getId());
        long adminId = daos.userRepository().findByUsername("admin").get().getId();
        StatsReport before = statsService.generate(adminId);

        BusinessRuleException error = assertThrows(BusinessRuleException.class,
                () -> adminService.takeDownItem(adminId, flow.itemId, "违规物品"));

        assertEquals("物品已完成流转，无法下架", error.getMessage());
        assertEquals(ItemStatus.COMPLETED, daos.itemRepository().findById(flow.itemId).get().getStatus());
        assertEquals(DealStatus.COMPLETED, daos.dealRepository().findById(flow.dealId).get().getStatus());
        StatsReport after = statsService.generate(adminId);
        assertEquals(before.getCompletedDeals(), after.getCompletedDeals());
        assertEquals(before.getCarbonSavedKg(), after.getCarbonSavedKg(), 0.001);
        assertTrue(new DataConsistencyChecker(database).checkAll().isEmpty());
    }

    private FlowContext createPendingFlow(String suffix) {
        User seller = authService.register("seller_" + suffix, "Secret123", "流程卖家");
        User buyer = authService.register("buyer_" + suffix, "Secret123", "流程买家");
        long itemId = publishItem(seller, "集成测试物品-" + suffix);
        long dealId = dealService.createIntent(itemId, buyer.getId(), "希望今晚交易");
        return new FlowContext(seller, buyer, itemId, dealId);
    }

    private long publishItem(User seller, String title) {
        List<Category> categories = itemService.categories();
        assertTrue(!categories.isEmpty());
        Item draft = new Item();
        draft.setCategoryId(categories.get(0).getId());
        draft.setTitle(title);
        draft.setDescription("用于验证完整流转链路与事务回滚");
        draft.setCondition(ItemCondition.GOOD);
        draft.setTradeType(TradeType.SELL);
        draft.setPrice(new BigDecimal("88"));
        return itemService.publish(seller.getId(), draft);
    }

    private void failAuditFor(String action) {
        database.execute("CREATE TRIGGER fail_operation_audit "
                + "BEFORE INSERT ON operation_logs "
                + "WHEN NEW.action = '" + action + "' "
                + "BEGIN SELECT RAISE(ABORT, 'forced audit failure'); END");
    }

    private static final class FlowContext {
        private final User seller;
        private final User buyer;
        private final long itemId;
        private final long dealId;

        private FlowContext(User seller, User buyer, long itemId, long dealId) {
            this.seller = seller;
            this.buyer = buyer;
            this.itemId = itemId;
            this.dealId = dealId;
        }
    }
}
