package com.senkoje.domain.repository;

import com.senkoje.domain.model.Folder;
import com.senkoje.domain.model.TargetLanguage;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Giao diện kho lưu trữ cho thư mục bộ thẻ và bảng liên kết nhiều-nhiều deck_folders.
 */
public interface FolderRepository {

    /**
     * Tạo mới một thư mục bộ thẻ.
     *
     * @param folder thông tin thư mục cần tạo
     * @return thư mục đã lưu kèm mã định danh sinh tự động
     */
    Folder create(Folder folder);

    /**
     * Tìm thư mục theo mã định danh duy nhất.
     *
     * @param folderId mã thư mục
     * @return thư mục tìm thấy nếu tồn tại
     */
    Optional<Folder> findById(long folderId);

    /**
     * Cập nhật thông tin của một thư mục đã tồn tại.
     *
     * @param folder thông tin thư mục cần cập nhật
     * @return thư mục sau khi cập nhật
     */
    Folder update(Folder folder);

    /**
     * Xóa một thư mục theo mã định danh (tự động xóa các dòng liên kết trong deck_folders nhờ ON DELETE CASCADE).
     *
     * @param folderId mã thư mục cần xóa
     * @return true nếu có bản ghi bị xóa
     */
    boolean deleteById(long folderId);

    /**
     * Lấy danh sách toàn bộ thư mục sắp xếp theo thứ tự hiển thị và mã định danh.
     *
     * @return danh sách toàn bộ thư mục
     */
    List<Folder> listAll();

    /**
     * Lấy danh sách thư mục hiển thị cho một ngôn ngữ đang học (bao gồm thư mục khớp ngôn ngữ và thư mục ALL).
     *
     * @param language ngôn ngữ đích cần lọc (nếu null sẽ trả về toàn bộ thư mục)
     * @return danh sách thư mục hiển thị cho ngôn ngữ đó
     */
    List<Folder> listByLanguage(TargetLanguage language);

    /**
     * Gắn một bộ thẻ vào một thư mục (bỏ qua an toàn nếu liên kết đã tồn tại).
     *
     * @param folderId mã thư mục
     * @param deckId mã bộ thẻ
     * @param addedAt thời điểm gắn bộ thẻ vào thư mục
     */
    void addDeckToFolder(long folderId, long deckId, Instant addedAt);

    /**
     * Gỡ liên kết giữa một bộ thẻ và một thư mục.
     *
     * @param folderId mã thư mục
     * @param deckId mã bộ thẻ
     * @return true nếu có liên kết bị gỡ bỏ
     */
    boolean removeDeckFromFolder(long folderId, long deckId);

    /**
     * Đồng bộ chính xác tập thư mục mà một bộ thẻ thuộc về trong cùng một giao dịch nguyên tử.
     *
     * @param deckId mã bộ thẻ
     * @param folderIds danh sách mã thư mục mục tiêu (có thể rỗng để chuyển về chưa phân loại)
     * @param addedAt thời điểm áp dụng cho các liên kết mới thêm
     */
    void setDeckFolders(long deckId, List<Long> folderIds, Instant addedAt);

    /**
     * Đồng bộ tập thư mục cho một bộ thẻ sử dụng thời gian hiện tại của hệ thống.
     *
     * @param deckId mã bộ thẻ
     * @param folderIds danh sách mã thư mục mục tiêu
     */
    default void setDeckFolders(long deckId, List<Long> folderIds) {
        setDeckFolders(deckId, folderIds, Instant.now());
    }

    /**
     * Tìm danh sách mã bộ thẻ thuộc một thư mục.
     *
     * @param folderId mã thư mục
     * @return danh sách mã bộ thẻ trong thư mục
     */
    List<Long> findDeckIdsByFolderId(long folderId);

    /**
     * Tìm danh sách mã bộ thẻ thuộc một thư mục và được lọc nghiêm ngặt theo ngôn ngữ đích của bộ thẻ.
     *
     * @param folderId mã thư mục
     * @param languageFilter ngôn ngữ đích bắt buộc của bộ thẻ (có thể null để không lọc)
     * @return danh sách mã bộ thẻ khớp điều kiện
     */
    List<Long> findDeckIdsByFolderId(long folderId, TargetLanguage languageFilter);

    /**
     * Tìm danh sách mã thư mục hiện đang chứa một bộ thẻ cụ thể.
     *
     * @param deckId mã bộ thẻ
     * @return danh sách mã thư mục chứa bộ thẻ
     */
    List<Long> findFolderIdsByDeckId(long deckId);

    /**
     * Tìm danh sách mã các bộ thẻ chưa được gắn vào bất kỳ thư mục nào, lọc theo ngôn ngữ nếu chỉ định.
     *
     * @param languageFilter ngôn ngữ đích của bộ thẻ (có thể null để lấy mọi ngôn ngữ)
     * @return danh sách mã bộ thẻ chưa phân loại
     */
    List<Long> findUncategorizedDeckIds(TargetLanguage languageFilter);

    /**
     * Tìm danh sách mã toàn bộ các bộ thẻ chưa được gắn vào bất kỳ thư mục nào.
     *
     * @return danh sách mã bộ thẻ chưa phân loại
     */
    default List<Long> findUncategorizedDeckIds() {
        return findUncategorizedDeckIds(null);
    }

    /**
     * Đếm số lượng bộ thẻ thuộc từng thư mục hiển thị, lọc nghiêm ngặt theo ngôn ngữ đích của bộ thẻ.
     *
     * @param languageFilter ngôn ngữ đích cần đếm (có thể null để đếm toàn bộ)
     * @return bản đồ ánh xạ từ mã thư mục sang số lượng bộ thẻ khớp ngôn ngữ
     */
    Map<Long, Integer> countDecksByFolderId(TargetLanguage languageFilter);
}
