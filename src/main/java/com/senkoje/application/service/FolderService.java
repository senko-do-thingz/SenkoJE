package com.senkoje.application.service;

import com.senkoje.domain.model.Deck;
import com.senkoje.domain.model.Folder;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.domain.repository.DeckRepository;
import com.senkoje.domain.repository.FolderRepository;
import com.senkoje.domain.service.FolderValidator;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Dịch vụ ứng dụng điều phối thao tác quản lý thư mục bộ thẻ theo quan hệ nhiều-nhiều (N-N),
 * luôn thực thi cách ly ngôn ngữ học tập (JA và EN) ngay cả với các thư mục có phạm vi ALL.
 */
public class FolderService {

    private final FolderRepository folderRepository;
    private final DeckRepository deckRepository;
    private final FolderValidator folderValidator;
    private final Clock clock;

    /**
     * Bản tóm tắt thư mục kèm số lượng bộ thẻ thuộc ngôn ngữ đang học hiện tại.
     *
     * @param folder thông tin thư mục
     * @param deckCount số lượng bộ thẻ khớp ngôn ngữ đang học bên trong thư mục
     */
    public record FolderSummary(Folder folder, int deckCount) {
    }

    /**
     * Khởi tạo dịch vụ thư mục sử dụng đồng hồ UTC mặc định của hệ thống.
     *
     * @param folderRepository kho lưu trữ thư mục
     * @param deckRepository kho lưu trữ bộ thẻ
     * @param folderValidator bộ kiểm tra hợp lệ thư mục
     */
    public FolderService(
            FolderRepository folderRepository,
            DeckRepository deckRepository,
            FolderValidator folderValidator
    ) {
        this(folderRepository, deckRepository, folderValidator, Clock.systemUTC());
    }

    /**
     * Khởi tạo dịch vụ thư mục với nguồn đồng hồ được tiêm vào phục vụ kiểm thử tất định.
     *
     * @param folderRepository kho lưu trữ thư mục
     * @param deckRepository kho lưu trữ bộ thẻ
     * @param folderValidator bộ kiểm tra hợp lệ thư mục
     * @param clock nguồn thời gian ứng dụng
     */
    public FolderService(
            FolderRepository folderRepository,
            DeckRepository deckRepository,
            FolderValidator folderValidator,
            Clock clock
    ) {
        this.folderRepository = Objects.requireNonNull(folderRepository, "folderRepository must not be null");
        this.deckRepository = Objects.requireNonNull(deckRepository, "deckRepository must not be null");
        this.folderValidator = Objects.requireNonNull(folderValidator, "folderValidator must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    /**
     * Tạo mới một thư mục bộ thẻ với thứ tự sắp xếp mặc định bằng 0.
     *
     * @param name tên thư mục
     * @param description mô tả ngắn (có thể null)
     * @param targetLanguage phạm vi ngôn ngữ của thư mục (JA, EN hoặc null đại diện cho ALL)
     * @return thư mục đã lưu thành công
     */
    public Folder createFolder(String name, String description, TargetLanguage targetLanguage) {
        return createFolder(name, description, targetLanguage, 0);
    }

    /**
     * Tạo mới một thư mục bộ thẻ sau khi chuẩn hóa và kiểm tra tính hợp lệ.
     *
     * @param name tên thư mục
     * @param description mô tả ngắn (có thể null)
     * @param targetLanguage phạm vi ngôn ngữ của thư mục (JA, EN hoặc null đại diện cho ALL)
     * @param sortOrder thứ tự sắp xếp không âm
     * @return thư mục đã lưu thành công
     */
    public Folder createFolder(String name, String description, TargetLanguage targetLanguage, int sortOrder) {
        Instant now = clock.instant();
        Folder candidate = new Folder(
                null,
                name == null ? null : name.trim(),
                normalizeDescription(description),
                targetLanguage,
                sortOrder,
                now,
                now
        );
        folderValidator.validate(candidate);
        return folderRepository.create(candidate);
    }

    /**
     * Đổi tên một thư mục hiện có sau khi kiểm tra tính hợp lệ.
     *
     * @param folderId mã thư mục
     * @param newName tên mới của thư mục
     * @return thư mục sau khi đổi tên
     */
    public Folder renameFolder(long folderId, String newName) {
        Folder existing = requireFolder(folderId);
        Folder updated = new Folder(
                existing.id(),
                newName == null ? null : newName.trim(),
                existing.description(),
                existing.targetLanguage(),
                existing.sortOrder(),
                existing.createdAt(),
                clock.instant()
        );
        folderValidator.validate(updated);
        return folderRepository.update(updated);
    }

    /**
     * Cập nhật thông tin tên, mô tả và phạm vi ngôn ngữ của thư mục hiện có (giữ nguyên thứ tự sắp xếp).
     *
     * @param folderId mã thư mục
     * @param name tên mới
     * @param description mô tả mới (có thể null)
     * @param targetLanguage phạm vi ngôn ngữ mới (JA, EN hoặc null đại diện cho ALL)
     * @return thư mục sau khi cập nhật
     */
    public Folder updateFolder(long folderId, String name, String description, TargetLanguage targetLanguage) {
        Folder existing = requireFolder(folderId);
        return updateFolder(folderId, name, description, targetLanguage, existing.sortOrder());
    }

    /**
     * Cập nhật toàn bộ thông tin của một thư mục hiện có sau khi kiểm tra hợp lệ.
     *
     * @param folderId mã thư mục
     * @param name tên mới
     * @param description mô tả mới (có thể null)
     * @param targetLanguage phạm vi ngôn ngữ mới (JA, EN hoặc null đại diện cho ALL)
     * @param sortOrder thứ tự sắp xếp mới
     * @return thư mục sau khi cập nhật
     */
    public Folder updateFolder(
            long folderId,
            String name,
            String description,
            TargetLanguage targetLanguage,
            int sortOrder
    ) {
        Folder existing = requireFolder(folderId);
        Folder updated = new Folder(
                existing.id(),
                name == null ? null : name.trim(),
                normalizeDescription(description),
                targetLanguage,
                sortOrder,
                existing.createdAt(),
                clock.instant()
        );
        folderValidator.validate(updated);
        return folderRepository.update(updated);
    }

    /**
     * Xóa một thư mục theo mã định danh mà không xóa bất kỳ bộ thẻ nào bên trong.
     *
     * @param folderId mã thư mục cần xóa
     * @return true nếu thư mục tồn tại và đã bị xóa
     */
    public boolean deleteFolder(long folderId) {
        return folderRepository.deleteById(folderId);
    }

    /**
     * Tìm thư mục theo mã định danh.
     *
     * @param folderId mã thư mục
     * @return thư mục nếu tồn tại
     */
    public Optional<Folder> getFolder(long folderId) {
        return folderRepository.findById(folderId);
    }

    /**
     * Lấy danh sách toàn bộ thư mục không phân biệt ngôn ngữ.
     *
     * @return danh sách toàn bộ thư mục
     */
    public List<Folder> listAllFolders() {
        return folderRepository.listAll();
    }

    /**
     * Lấy danh sách thư mục hiển thị cho ngôn ngữ đang học hiện tại (khớp ngôn ngữ hoặc phạm vi ALL).
     *
     * @param activeLanguage ngôn ngữ đang học (JA hoặc EN); nếu null sẽ trả về toàn bộ thư mục
     * @return danh sách thư mục hiển thị
     */
    public List<Folder> listVisibleFolders(TargetLanguage activeLanguage) {
        return folderRepository.listByLanguage(activeLanguage);
    }

    /**
     * Lấy danh sách thư mục hiển thị kèm số lượng bộ thẻ đã được lọc chặt theo ngôn ngữ đang học.
     *
     * @param activeLanguage ngôn ngữ đang học (JA hoặc EN); nếu null sẽ đếm tất cả bộ thẻ
     * @return danh sách bản tóm tắt thư mục và số lượng bộ thẻ
     */
    public List<FolderSummary> listVisibleFolderSummaries(TargetLanguage activeLanguage) {
        List<Folder> visibleFolders = folderRepository.listByLanguage(activeLanguage);
        Map<Long, Integer> countsByFolderId = folderRepository.countDecksByFolderId(activeLanguage);
        List<FolderSummary> summaries = new ArrayList<>(visibleFolders.size());
        for (Folder folder : visibleFolders) {
            int count = countsByFolderId.getOrDefault(folder.id(), 0);
            summaries.add(new FolderSummary(folder, count));
        }
        return List.copyOf(summaries);
    }

    /**
     * Gắn một bộ thẻ vào một thư mục theo quan hệ nhiều-nhiều (một bộ thẻ có thể nằm trong nhiều thư mục).
     *
     * @param folderId mã thư mục
     * @param deckId mã bộ thẻ
     */
    public void addDeckToFolder(long folderId, long deckId) {
        Folder folder = requireFolder(folderId);
        Deck deck = requireDeck(deckId);
        if (!folder.isVisibleFor(deck.targetLanguage())) {
            throw new IllegalArgumentException(
                    "Folder " + folderId + " (" + folder.targetLanguageCode()
                            + ") does not accept deck language " + deck.targetLanguage());
        }
        folderRepository.addDeckToFolder(folderId, deckId, clock.instant());
    }

    /**
     * Gỡ một bộ thẻ khỏi một thư mục.
     *
     * @param folderId mã thư mục
     * @param deckId mã bộ thẻ
     * @return true nếu liên kết tồn tại và đã được gỡ bỏ
     */
    public boolean removeDeckFromFolder(long folderId, long deckId) {
        return folderRepository.removeDeckFromFolder(folderId, deckId);
    }

    /**
     * Đồng bộ toàn bộ danh sách thư mục mà một bộ thẻ thuộc về (cho phép 0, 1 hoặc nhiều thư mục).
     *
     * @param deckId mã bộ thẻ
     * @param folderIds danh sách mã thư mục được chọn
     */
    public void setDeckFolders(long deckId, List<Long> folderIds) {
        Deck deck = requireDeck(deckId);
        Set<Long> deduplicatedIds = new LinkedHashSet<>();
        if (folderIds != null) {
            for (Long folderId : folderIds) {
                if (folderId == null) {
                    throw new IllegalArgumentException("Folder id must not be null");
                }
                Folder folder = requireFolder(folderId);
                if (!folder.isVisibleFor(deck.targetLanguage())) {
                    throw new IllegalArgumentException(
                            "Folder " + folderId + " (" + folder.targetLanguageCode()
                                    + ") does not accept deck language " + deck.targetLanguage());
                }
                deduplicatedIds.add(folderId);
            }
        }
        folderRepository.setDeckFolders(deckId, List.copyOf(deduplicatedIds), clock.instant());
    }

    /**
     * Lấy danh sách mã thư mục hiện đang chứa một bộ thẻ.
     *
     * @param deckId mã bộ thẻ
     * @return danh sách mã thư mục
     */
    public List<Long> getFolderIdsForDeck(long deckId) {
        return folderRepository.findFolderIdsByDeckId(deckId);
    }

    /**
     * Lấy danh sách bộ thẻ bên trong một thư mục, LUÔN lọc nghiêm ngặt theo ngôn ngữ đang học
     * để bộ thẻ tiếng Nhật không bao giờ rò rỉ sang chế độ tiếng Anh (kể cả khi thư mục có phạm vi ALL).
     *
     * @param folderId mã thư mục
     * @param activeLanguage ngôn ngữ đang học hiện tại (JA hoặc EN); nếu null sẽ không lọc ngôn ngữ
     * @return danh sách bộ thẻ khớp thư mục và ngôn ngữ đang học
     */
    public List<Deck> listDecksInFolder(long folderId, TargetLanguage activeLanguage) {
        Folder folder = requireFolder(folderId);
        if (activeLanguage != null && !folder.isVisibleFor(activeLanguage)) {
            return List.of();
        }
        List<Long> deckIds = folderRepository.findDeckIdsByFolderId(folderId, activeLanguage);
        return resolveDecksInOrder(deckIds, activeLanguage);
    }

    /**
     * Lấy danh sách mã bộ thẻ chưa được gắn vào bất kỳ thư mục nào, lọc theo ngôn ngữ đang học.
     *
     * @param activeLanguage ngôn ngữ đang học hiện tại (JA hoặc EN); nếu null sẽ lấy tất cả ngôn ngữ
     * @return danh sách mã bộ thẻ chưa phân loại
     */
    public List<Long> findUncategorizedDeckIds(TargetLanguage activeLanguage) {
        return folderRepository.findUncategorizedDeckIds(activeLanguage);
    }

    /**
     * Lấy danh sách bộ thẻ chưa được phân loại vào bất kỳ thư mục nào, lọc theo ngôn ngữ đang học.
     *
     * @param activeLanguage ngôn ngữ đang học hiện tại (JA hoặc EN); nếu null sẽ lấy tất cả ngôn ngữ
     * @return danh sách bộ thẻ chưa phân loại
     */
    public List<Deck> listUncategorizedDecks(TargetLanguage activeLanguage) {
        List<Long> deckIds = folderRepository.findUncategorizedDeckIds(activeLanguage);
        return resolveDecksInOrder(deckIds, activeLanguage);
    }

    /**
     * Đếm số lượng bộ thẻ chưa phân loại theo ngôn ngữ đang học.
     *
     * @param activeLanguage ngôn ngữ đang học hiện tại (JA hoặc EN); nếu null sẽ đếm tất cả
     * @return số lượng bộ thẻ chưa thuộc thư mục nào
     */
    public int countUncategorizedDecks(TargetLanguage activeLanguage) {
        return folderRepository.findUncategorizedDeckIds(activeLanguage).size();
    }

    /**
     * Đếm số lượng bộ thẻ trong từng thư mục hiển thị theo ngôn ngữ đang học hiện tại.
     *
     * @param activeLanguage ngôn ngữ đang học hiện tại (JA hoặc EN); nếu null sẽ đếm toàn bộ
     * @return bản đồ ánh xạ từ mã thư mục sang số lượng bộ thẻ khớp ngôn ngữ
     */
    public Map<Long, Integer> countDecksByFolder(TargetLanguage activeLanguage) {
        return folderRepository.countDecksByFolderId(activeLanguage);
    }

    private List<Deck> resolveDecksInOrder(List<Long> deckIds, TargetLanguage activeLanguage) {
        if (deckIds.isEmpty()) {
            return List.of();
        }
        List<Deck> candidateDecks = activeLanguage == null
                ? deckRepository.findAll()
                : deckRepository.search(null, activeLanguage, null);
        Map<Long, Deck> decksById = new LinkedHashMap<>(candidateDecks.size());
        for (Deck deck : candidateDecks) {
            if (activeLanguage == null || deck.targetLanguage() == activeLanguage) {
                decksById.put(deck.id(), deck);
            }
        }
        List<Deck> ordered = new ArrayList<>(deckIds.size());
        for (Long deckId : deckIds) {
            Deck deck = decksById.get(deckId);
            if (deck != null) {
                ordered.add(deck);
            }
        }
        return List.copyOf(ordered);
    }

    private Folder requireFolder(long folderId) {
        return folderRepository.findById(folderId)
                .orElseThrow(() -> new IllegalArgumentException("Folder not found: " + folderId));
    }

    private Deck requireDeck(long deckId) {
        return deckRepository.findById(deckId)
                .orElseThrow(() -> new IllegalArgumentException("Deck not found: " + deckId));
    }

    private String normalizeDescription(String description) {
        if (description == null) {
            return null;
        }
        String trimmed = description.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
