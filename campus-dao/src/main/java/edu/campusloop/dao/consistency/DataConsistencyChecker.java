package edu.campusloop.dao.consistency;

import edu.campusloop.core.exception.DataAccessException;
import edu.campusloop.dao.db.DatabaseManager;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/**
 * 数据库层面的业务一致性检查。
 * <p>
 * 外键、唯一约束和 CHECK 只能保证单表结构合法，无法表达“流转完成时物品也应完成”
 * 这类跨表业务规则。服务层实现后由业务保证；本检查器用于在开发、验收和升级数据时
 * 发现已经存在的不一致，避免错误数据被统计和展示。
 * <p>
 * 检查只读，不修改任何数据。
 */
public final class DataConsistencyChecker {

    /** 流转已完成，但关联物品状态不是已完成。 */
    public static final String DEAL_COMPLETED_ITEM_NOT = "DEAL_COMPLETED_ITEM_NOT";
    /** 物品已完成，但没有任何已完成的流转记录支持这一状态。 */
    public static final String ITEM_COMPLETED_WITHOUT_DEAL = "ITEM_COMPLETED_WITHOUT_DEAL";
    /** 评价挂在未完成的流转上。 */
    public static final String REVIEW_ON_UNFINISHED_DEAL = "REVIEW_ON_UNFINISHED_DEAL";
    /** 评价人或被评价人不是该流转的买卖双方。 */
    public static final String REVIEW_NOT_PARTICIPANT = "REVIEW_NOT_PARTICIPANT";
    /** 买家与卖家是同一个人。 */
    public static final String SELF_DEAL = "SELF_DEAL";
    /** 同一物品存在多条已完成流转。 */
    public static final String MULTIPLE_COMPLETED_DEALS = "MULTIPLE_COMPLETED_DEALS";
    /** 同一物品同时存在多条已接受的流转。 */
    public static final String MULTIPLE_ACCEPTED_DEALS = "MULTIPLE_ACCEPTED_DEALS";
    /** 完成时间与状态不一致。 */
    public static final String COMPLETED_AT_MISMATCH = "COMPLETED_AT_MISMATCH";
    /** 流转记录中的卖家不是物品发布者。 */
    public static final String SELLER_NOT_ITEM_OWNER = "SELLER_NOT_ITEM_OWNER";
    /** 流转已接受，但物品没有进入预订状态。 */
    public static final String DEAL_ACCEPTED_ITEM_NOT_RESERVED = "DEAL_ACCEPTED_ITEM_NOT_RESERVED";
    /** 物品处于预订状态，但没有已接受流转。 */
    public static final String ITEM_RESERVED_WITHOUT_ACCEPTED_DEAL = "ITEM_RESERVED_WITHOUT_ACCEPTED_DEAL";
    /** SQLite 外键检查发现孤立记录。 */
    public static final String SQLITE_FOREIGN_KEY_VIOLATION = "SQLITE_FOREIGN_KEY_VIOLATION";
    /** SQLite 文件完整性检查未通过。 */
    public static final String SQLITE_INTEGRITY_ERROR = "SQLITE_INTEGRITY_ERROR";

    private final DatabaseManager database;

    public DataConsistencyChecker(DatabaseManager database) {
        this.database = database;
    }

    /**
     * 执行全部检查，返回所有发现的问题。空列表表示未发现不一致。
     */
    public List<ConsistencyIssue> checkAll() {
        return database.inTransaction(connection -> {
            List<ConsistencyIssue> issues = new ArrayList<>();
            issues.addAll(findDealCompletedButItemNot());
            issues.addAll(findItemCompletedWithoutDeal());
            issues.addAll(findReviewOnUnfinishedDeal());
            issues.addAll(findReviewNotParticipant());
            issues.addAll(findSelfDeal());
            issues.addAll(findMultipleCompletedDeals());
            issues.addAll(findMultipleAcceptedDeals());
            issues.addAll(findCompletedAtMismatch());
            issues.addAll(findSellerNotItemOwner());
            issues.addAll(findAcceptedDealWithItemNotReserved());
            issues.addAll(findReservedItemWithoutAcceptedDeal());
            issues.addAll(findForeignKeyViolations());
            issues.addAll(findIntegrityErrors());
            return issues;
        });
    }

    /** 流转已完成，物品却不是 COMPLETED。 */
    List<ConsistencyIssue> findDealCompletedButItemNot() {
        return collect(
                "SELECT d.id, d.item_id, i.status AS item_status"
                        + " FROM deals d JOIN items i ON i.id = d.item_id"
                        + " WHERE d.status = 'COMPLETED' AND i.status <> 'COMPLETED'",
                DEAL_COMPLETED_ITEM_NOT,
                new RowReader() {
                    @Override
                    public ConsistencyIssue read(ResultSet rs) throws SQLException {
                        return new ConsistencyIssue(DEAL_COMPLETED_ITEM_NOT,
                                "流转 #" + rs.getLong("id") + " 已完成，但物品 #"
                                        + rs.getLong("item_id") + " 状态为 " + rs.getString("item_status"),
                                rs.getLong("id"));
                    }
                });
    }

    /** 物品已完成，但没有已完成的流转记录。 */
    List<ConsistencyIssue> findItemCompletedWithoutDeal() {
        return collect(
                "SELECT i.id FROM items i"
                        + " WHERE i.status = 'COMPLETED'"
                        + " AND NOT EXISTS (SELECT 1 FROM deals d"
                        + "   WHERE d.item_id = i.id AND d.status = 'COMPLETED')",
                ITEM_COMPLETED_WITHOUT_DEAL,
                new RowReader() {
                    @Override
                    public ConsistencyIssue read(ResultSet rs) throws SQLException {
                        return new ConsistencyIssue(ITEM_COMPLETED_WITHOUT_DEAL,
                                "物品 #" + rs.getLong("id") + " 标记为已完成，但缺少已完成的流转记录",
                                rs.getLong("id"));
                    }
                });
    }

    /** 评价挂在未完成的流转上。 */
    List<ConsistencyIssue> findReviewOnUnfinishedDeal() {
        return collect(
                "SELECT r.id, r.deal_id, d.status AS deal_status"
                        + " FROM reviews r JOIN deals d ON d.id = r.deal_id"
                        + " WHERE d.status <> 'COMPLETED'",
                REVIEW_ON_UNFINISHED_DEAL,
                new RowReader() {
                    @Override
                    public ConsistencyIssue read(ResultSet rs) throws SQLException {
                        return new ConsistencyIssue(REVIEW_ON_UNFINISHED_DEAL,
                                "评价 #" + rs.getLong("id") + " 所属流转 #" + rs.getLong("deal_id")
                                        + " 状态为 " + rs.getString("deal_status"),
                                rs.getLong("id"));
                    }
                });
    }

    /** 评价人或被评价人不是该流转的买卖双方。 */
    List<ConsistencyIssue> findReviewNotParticipant() {
        return collect(
                "SELECT r.id, r.deal_id FROM reviews r JOIN deals d ON d.id = r.deal_id"
                        + " WHERE NOT ("
                        + "   (r.reviewer_id = d.buyer_id AND r.reviewee_id = d.seller_id)"
                        + "   OR (r.reviewer_id = d.seller_id AND r.reviewee_id = d.buyer_id))",
                REVIEW_NOT_PARTICIPANT,
                new RowReader() {
                    @Override
                    public ConsistencyIssue read(ResultSet rs) throws SQLException {
                        return new ConsistencyIssue(REVIEW_NOT_PARTICIPANT,
                                "评价 #" + rs.getLong("id") + " 的双方不是流转 #"
                                        + rs.getLong("deal_id") + " 的买卖双方",
                                rs.getLong("id"));
                    }
                });
    }

    /** 买家与卖家相同。 */
    List<ConsistencyIssue> findSelfDeal() {
        return collect(
                "SELECT id FROM deals WHERE buyer_id = seller_id",
                SELF_DEAL,
                new RowReader() {
                    @Override
                    public ConsistencyIssue read(ResultSet rs) throws SQLException {
                        return new ConsistencyIssue(SELF_DEAL,
                                "流转 #" + rs.getLong("id") + " 的买家与卖家相同", rs.getLong("id"));
                    }
                });
    }

    /** 同一物品存在多条已完成流转。 */
    List<ConsistencyIssue> findMultipleCompletedDeals() {
        return collect(
                "SELECT item_id, COUNT(*) AS total FROM deals"
                        + " WHERE status = 'COMPLETED' GROUP BY item_id HAVING COUNT(*) > 1",
                MULTIPLE_COMPLETED_DEALS,
                new RowReader() {
                    @Override
                    public ConsistencyIssue read(ResultSet rs) throws SQLException {
                        return new ConsistencyIssue(MULTIPLE_COMPLETED_DEALS,
                                "物品 #" + rs.getLong("item_id") + " 有 "
                                        + rs.getInt("total") + " 条已完成流转",
                                rs.getLong("item_id"));
                    }
                });
    }

    /** 同一物品同时存在多条已接受流转，会导致重复预订。 */
    List<ConsistencyIssue> findMultipleAcceptedDeals() {
        return collect(
                "SELECT item_id, COUNT(*) AS total FROM deals"
                        + " WHERE status = 'ACCEPTED' GROUP BY item_id HAVING COUNT(*) > 1",
                MULTIPLE_ACCEPTED_DEALS,
                new RowReader() {
                    @Override
                    public ConsistencyIssue read(ResultSet rs) throws SQLException {
                        return new ConsistencyIssue(MULTIPLE_ACCEPTED_DEALS,
                                "物品 #" + rs.getLong("item_id") + " 同时有 "
                                        + rs.getInt("total") + " 条已接受流转",
                                rs.getLong("item_id"));
                    }
                });
    }

    /** 已完成状态缺少成交时间，或未完成状态却写了成交时间。 */
    List<ConsistencyIssue> findCompletedAtMismatch() {
        return collect(
                "SELECT id, status, completed_at FROM deals WHERE"
                        + " (status = 'COMPLETED' AND (completed_at IS NULL OR TRIM(completed_at) = ''))"
                        + " OR (status <> 'COMPLETED' AND completed_at IS NOT NULL"
                        + "     AND TRIM(completed_at) <> '')",
                COMPLETED_AT_MISMATCH,
                new RowReader() {
                    @Override
                    public ConsistencyIssue read(ResultSet rs) throws SQLException {
                        return new ConsistencyIssue(COMPLETED_AT_MISMATCH,
                                "流转 #" + rs.getLong("id") + " 状态为 " + rs.getString("status")
                                        + "，成交时间与状态不匹配",
                                rs.getLong("id"));
                    }
                });
    }

    /** 流转卖家必须是物品发布者，否则权限判断和统计口径都不可信。 */
    List<ConsistencyIssue> findSellerNotItemOwner() {
        return collect(
                "SELECT d.id, d.item_id, d.seller_id, i.owner_id"
                        + " FROM deals d JOIN items i ON i.id = d.item_id"
                        + " WHERE d.seller_id <> i.owner_id",
                SELLER_NOT_ITEM_OWNER,
                new RowReader() {
                    @Override
                    public ConsistencyIssue read(ResultSet rs) throws SQLException {
                        return new ConsistencyIssue(SELLER_NOT_ITEM_OWNER,
                                "流转 #" + rs.getLong("id") + " 的卖家 #" + rs.getLong("seller_id")
                                        + " 不是物品 #" + rs.getLong("item_id")
                                        + " 的发布者 #" + rs.getLong("owner_id"),
                                rs.getLong("id"));
                    }
                });
    }

    /** 已接受流转必须把物品锁定为 RESERVED。 */
    List<ConsistencyIssue> findAcceptedDealWithItemNotReserved() {
        return collect(
                "SELECT d.id, d.item_id, i.status AS item_status"
                        + " FROM deals d JOIN items i ON i.id = d.item_id"
                        + " WHERE d.status = 'ACCEPTED' AND i.status <> 'RESERVED'",
                DEAL_ACCEPTED_ITEM_NOT_RESERVED,
                new RowReader() {
                    @Override
                    public ConsistencyIssue read(ResultSet rs) throws SQLException {
                        return new ConsistencyIssue(DEAL_ACCEPTED_ITEM_NOT_RESERVED,
                                "流转 #" + rs.getLong("id") + " 已接受，但物品 #"
                                        + rs.getLong("item_id") + " 状态为 " + rs.getString("item_status"),
                                rs.getLong("id"));
                    }
                });
    }

    /** RESERVED 物品必须有一条已接受流转；多条已接受由另一规则报告。 */
    List<ConsistencyIssue> findReservedItemWithoutAcceptedDeal() {
        return collect(
                "SELECT i.id FROM items i WHERE i.status = 'RESERVED'"
                        + " AND NOT EXISTS (SELECT 1 FROM deals d"
                        + "   WHERE d.item_id = i.id AND d.status = 'ACCEPTED')",
                ITEM_RESERVED_WITHOUT_ACCEPTED_DEAL,
                new RowReader() {
                    @Override
                    public ConsistencyIssue read(ResultSet rs) throws SQLException {
                        return new ConsistencyIssue(ITEM_RESERVED_WITHOUT_ACCEPTED_DEAL,
                                "物品 #" + rs.getLong("id") + " 处于预订状态，但缺少已接受的流转记录",
                                rs.getLong("id"));
                    }
                });
    }

    /** 使用 SQLite 原生外键检查补足仓储查询无法发现的孤立记录。 */
    List<ConsistencyIssue> findForeignKeyViolations() {
        return collect(
                "PRAGMA foreign_key_check",
                SQLITE_FOREIGN_KEY_VIOLATION,
                new RowReader() {
                    @Override
                    public ConsistencyIssue read(ResultSet rs) throws SQLException {
                        long rowId = rs.getLong("rowid");
                        return new ConsistencyIssue(SQLITE_FOREIGN_KEY_VIOLATION,
                                "表 " + rs.getString("table") + " 的记录 #" + rowId
                                        + " 引用了不存在的 " + rs.getString("parent") + " 记录",
                                rowId);
                    }
                });
    }

    /** quick_check 比 integrity_check 更适合每次验收运行，返回 ok 表示文件健康。 */
    List<ConsistencyIssue> findIntegrityErrors() {
        return collect(
                "SELECT quick_check AS detail FROM pragma_quick_check WHERE quick_check <> 'ok'",
                SQLITE_INTEGRITY_ERROR,
                new RowReader() {
                    @Override
                    public ConsistencyIssue read(ResultSet rs) throws SQLException {
                        return new ConsistencyIssue(SQLITE_INTEGRITY_ERROR,
                                "SQLite 文件完整性异常：" + rs.getString("detail"), 0L);
                    }
                });
    }

    private List<ConsistencyIssue> collect(String sql, String rule, RowReader reader) {
        Connection transactionConnection = database.currentTransactionConnection();
        if (transactionConnection != null) {
            return collect(transactionConnection, sql, rule, reader);
        }
        try (Connection connection = database.openConnection()) {
            return collect(connection, sql, rule, reader);
        } catch (SQLException e) {
            throw new DataAccessException("数据一致性检查失败，请稍后重试",
                    "一致性检查：" + rule + "：" + sql, e);
        }
    }

    private List<ConsistencyIssue> collect(Connection connection, String sql,
                                           String rule, RowReader reader) {
        List<ConsistencyIssue> issues = new ArrayList<>();
        try (Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(sql)) {
            while (resultSet.next()) {
                issues.add(reader.read(resultSet));
            }
            return issues;
        } catch (SQLException e) {
            throw new DataAccessException("数据一致性检查失败，请稍后重试",
                    "一致性检查：" + rule + "：" + sql, e);
        }
    }

    private interface RowReader {
        ConsistencyIssue read(ResultSet resultSet) throws SQLException;
    }
}
