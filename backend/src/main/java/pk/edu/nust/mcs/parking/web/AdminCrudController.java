package pk.edu.nust.mcs.parking.web;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalTime;
import java.util.List;
import java.util.Locale;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import pk.edu.nust.mcs.parking.domain.error.DuplicateResourceException;
import pk.edu.nust.mcs.parking.domain.error.ResourceNotFoundException;
import pk.edu.nust.mcs.parking.domain.error.SlotConflictException;
import pk.edu.nust.mcs.parking.domain.plate.PlateFormat;
import pk.edu.nust.mcs.parking.domain.plate.PlateNumber;
import pk.edu.nust.mcs.parking.domain.slot.SlotStatus;
import pk.edu.nust.mcs.parking.domain.tariff.TariffType;
import pk.edu.nust.mcs.parking.domain.user.Role;
import pk.edu.nust.mcs.parking.infrastructure.persistence.FlaggedPlateEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.FlaggedPlateRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ParkingLotEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ParkingLotRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.PersistenceMapper;
import pk.edu.nust.mcs.parking.infrastructure.persistence.SectionEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.SectionRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.SlotEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.SlotRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.TariffEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.TariffRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.UserEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.UserRepository;

/**
 * Administrator CRUD endpoints for lots, sections, slots, tariffs, users, and flagged plates.
 */
@RestController
@RequestMapping("/api/admin")
public class AdminCrudController {

    private final ParkingLotRepository lots;
    private final SectionRepository sections;
    private final SlotRepository slots;
    private final TariffRepository tariffs;
    private final UserRepository users;
    private final FlaggedPlateRepository flaggedPlates;
    private final PasswordEncoder passwordEncoder;
    private final Clock clock;

    public AdminCrudController(
            ParkingLotRepository lots,
            SectionRepository sections,
            SlotRepository slots,
            TariffRepository tariffs,
            UserRepository users,
            FlaggedPlateRepository flaggedPlates,
            PasswordEncoder passwordEncoder,
            Clock clock) {
        this.lots = lots;
        this.sections = sections;
        this.slots = slots;
        this.tariffs = tariffs;
        this.users = users;
        this.flaggedPlates = flaggedPlates;
        this.passwordEncoder = passwordEncoder;
        this.clock = clock;
    }

    public record LotRequest(
            @NotBlank @Size(max = 120) String name,
            @NotBlank @Size(max = 255) String address,
            double latitude,
            double longitude,
            @NotNull PlateFormat plateFormat,
            Boolean active) {
    }

    public record LotDto(
            long id, String name, String address, double latitude, double longitude,
            PlateFormat plateFormat, boolean active) {
    }

    public record CreateSectionRequest(@NotNull Long lotId, @NotBlank @Size(max = 16) String code) {
    }

    public record SectionDto(long id, long lotId, String code) {
    }

    public record CreateSlotRequest(
            @NotNull Long sectionId,
            @Positive int number,
            @PositiveOrZero int distanceRank,
            SlotStatus status) {
    }

    public record PatchSlotRequest(SlotStatus status, @PositiveOrZero Integer distanceRank) {
    }

    public record SlotDto(
            long id, long sectionId, String sectionCode, int number, String label,
            int distanceRank, SlotStatus status) {
    }

    public record TariffRequest(
            @NotNull Long lotId,
            @NotNull TariffType type,
            @PositiveOrZero long ratePaisa,
            @PositiveOrZero Long peakRatePaisa,
            LocalTime peakStart,
            LocalTime peakEnd,
            @Min(0) int graceMinutes) {
    }

    public record TariffDto(
            long id, long lotId, TariffType type, long ratePaisa, Long peakRatePaisa,
            LocalTime peakStart, LocalTime peakEnd, int graceMinutes) {
    }

    public record CreateUserRequest(
            @NotBlank @Size(max = 120) String fullName,
            @NotBlank @Email @Size(max = 190) String email,
            @NotBlank @Size(min = 8, max = 100) String password,
            @NotNull Role role,
            Boolean enabled) {
    }

    public record PatchUserRequest(
            @Size(max = 120) String fullName,
            @Size(min = 8, max = 100) String password,
            Role role,
            Boolean enabled) {
    }

    public record AdminUserDto(
            long id, String fullName, String email, Role role, boolean enabled, Instant createdAt) {
    }

    public record CreateFlaggedPlateRequest(
            @NotBlank @Size(max = 32) String plate,
            @NotBlank @Size(max = 255) String reason,
            Boolean active) {
    }

    public record PatchFlaggedPlateRequest(@Size(max = 255) String reason, Boolean active) {
    }

    public record FlaggedPlateDto(long id, String plate, String reason, boolean active) {
    }

    // ---- Lots ----

    @GetMapping("/lots")
    @Transactional(readOnly = true)
    public List<LotDto> listLots() {
        return lots.findAll().stream().map(AdminCrudController::toLotDto).toList();
    }

    @PostMapping("/lots")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public LotDto createLot(@Valid @RequestBody LotRequest req) {
        if (lots.findByNameIgnoreCase(req.name().trim()).isPresent()) {
            throw new DuplicateResourceException("Parking lot already exists: " + req.name().trim());
        }
        ParkingLotEntity saved = lots.save(new ParkingLotEntity(
                req.name().trim(),
                req.address().trim(),
                req.latitude(),
                req.longitude(),
                req.plateFormat(),
                req.active() == null || req.active()
        ));
        return toLotDto(saved);
    }

    @PutMapping("/lots/{id}")
    @Transactional
    public LotDto updateLot(@PathVariable long id, @Valid @RequestBody LotRequest req) {
        ParkingLotEntity lot = lots.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Parking lot not found: " + id));
        lots.findByNameIgnoreCase(req.name().trim())
                .filter(existing -> !existing.getId().equals(id))
                .ifPresent(existing -> {
                    throw new DuplicateResourceException("Parking lot already exists: " + req.name().trim());
                });
        lot.setName(req.name().trim());
        lot.setAddress(req.address().trim());
        lot.setLatitude(req.latitude());
        lot.setLongitude(req.longitude());
        lot.setPlateFormat(req.plateFormat());
        if (req.active() != null) {
            lot.setActive(req.active());
        }
        return toLotDto(lots.save(lot));
    }

    // ---- Sections ----

    @GetMapping("/sections")
    @Transactional(readOnly = true)
    public List<SectionDto> listSections(@RequestParam(required = false) Long lotId) {
        List<SectionEntity> list = lotId != null ? sections.findByLotIdOrderByIdAsc(lotId) : sections.findAll();
        return list.stream().map(s -> new SectionDto(s.getId(), s.getLot().getId(), s.getCode())).toList();
    }

    @PostMapping("/sections")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public SectionDto createSection(@Valid @RequestBody CreateSectionRequest req) {
        ParkingLotEntity lot = lots.findById(req.lotId())
                .orElseThrow(() -> new ResourceNotFoundException("Parking lot not found: " + req.lotId()));
        String code = req.code().trim().toUpperCase(Locale.ROOT);
        if (sections.existsByLotIdAndCodeIgnoreCase(lot.getId(), code)) {
            throw new DuplicateResourceException("Section " + code + " already exists in lot " + lot.getName());
        }
        SectionEntity saved = sections.save(new SectionEntity(lot, code));
        return new SectionDto(saved.getId(), lot.getId(), saved.getCode());
    }

    @DeleteMapping("/sections/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void deleteSection(@PathVariable long id) {
        SectionEntity section = sections.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Section not found: " + id));
        if (slots.existsBySectionId(id)) {
            throw new SlotConflictException("Cannot delete section " + section.getCode() + " while it still has slots");
        }
        sections.delete(section);
    }

    // ---- Slots ----

    @GetMapping("/slots")
    @Transactional(readOnly = true)
    public List<SlotDto> listSlots(@RequestParam(required = false) Long lotId) {
        List<SlotEntity> list = lotId != null
                ? slots.findWithSectionByLotId(lotId)
                : slots.findAll();
        return list.stream().map(AdminCrudController::toSlotDto).toList();
    }

    @PostMapping("/slots")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public SlotDto createSlot(@Valid @RequestBody CreateSlotRequest req) {
        SectionEntity section = sections.findById(req.sectionId())
                .orElseThrow(() -> new ResourceNotFoundException("Section not found: " + req.sectionId()));
        if (slots.existsBySectionIdAndNumber(section.getId(), req.number())) {
            throw new DuplicateResourceException(
                    "Slot number " + req.number() + " already exists in section " + section.getCode());
        }
        SlotStatus initialStatus = req.status() != null ? req.status() : SlotStatus.FREE;
        SlotEntity saved = slots.save(new SlotEntity(section, req.number(), req.distanceRank(), initialStatus));
        return toSlotDto(saved);
    }

    @PatchMapping("/slots/{id}")
    @Transactional
    public SlotDto patchSlot(@PathVariable long id, @Valid @RequestBody PatchSlotRequest req) {
        SlotEntity slot = slots.findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("Slot not found: " + id));
        if (req.status() != null) {
            if (req.status() == SlotStatus.OUT_OF_SERVICE
                    && (slot.getStatus() == SlotStatus.OCCUPIED || slot.getStatus() == SlotStatus.RESERVED)) {
                throw new SlotConflictException(
                        "Cannot mark slot " + slot.label() + " OUT_OF_SERVICE while " + slot.getStatus());
            }
            slot.setStatus(req.status());
        }
        if (req.distanceRank() != null) {
            slot.setDistanceRank(req.distanceRank());
        }
        return toSlotDto(slots.save(slot));
    }

    // ---- Tariffs ----

    @GetMapping("/tariffs")
    @Transactional(readOnly = true)
    public List<TariffDto> listTariffs(@RequestParam(required = false) Long lotId) {
        List<TariffEntity> list = lotId != null
                ? tariffs.findByLotIdIn(List.of(lotId))
                : tariffs.findAll();
        return list.stream().map(AdminCrudController::toTariffDto).toList();
    }

    @PostMapping("/tariffs")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public TariffDto createTariff(@Valid @RequestBody TariffRequest req) {
        ParkingLotEntity lot = lots.findById(req.lotId())
                .orElseThrow(() -> new ResourceNotFoundException("Parking lot not found: " + req.lotId()));
        TariffEntity candidate = new TariffEntity(
                lot,
                req.type(),
                req.ratePaisa(),
                req.peakRatePaisa(),
                req.peakStart(),
                req.peakEnd(),
                req.graceMinutes()
        );
        PersistenceMapper.toDomain(candidate);
        return toTariffDto(tariffs.save(candidate));
    }

    @PutMapping("/tariffs/{id}")
    @Transactional
    public TariffDto updateTariff(@PathVariable long id, @Valid @RequestBody TariffRequest req) {
        TariffEntity tariff = tariffs.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Tariff not found: " + id));
        ParkingLotEntity lot = lots.findById(req.lotId())
                .orElseThrow(() -> new ResourceNotFoundException("Parking lot not found: " + req.lotId()));
        tariff.setLot(lot);
        tariff.setType(req.type());
        tariff.setRatePaisa(req.ratePaisa());
        tariff.setPeakRatePaisa(req.peakRatePaisa());
        tariff.setPeakStart(req.peakStart());
        tariff.setPeakEnd(req.peakEnd());
        tariff.setGraceMinutes(req.graceMinutes());
        PersistenceMapper.toDomain(tariff);
        return toTariffDto(tariffs.save(tariff));
    }

    // ---- Users ----

    @GetMapping("/users")
    @Transactional(readOnly = true)
    public List<AdminUserDto> listUsers() {
        return users.findAll().stream().map(AdminCrudController::toUserDto).toList();
    }

    @PostMapping("/users")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public AdminUserDto createUser(@Valid @RequestBody CreateUserRequest req) {
        String email = req.email().trim().toLowerCase(Locale.ROOT);
        if (users.existsByEmailIgnoreCase(email)) {
            throw new DuplicateResourceException("An account with this email already exists");
        }
        UserEntity saved = users.save(new UserEntity(
                req.fullName().trim(),
                email,
                passwordEncoder.encode(req.password()),
                req.role(),
                req.enabled() == null || req.enabled(),
                clock.instant()
        ));
        return toUserDto(saved);
    }

    @PatchMapping("/users/{id}")
    @Transactional
    public AdminUserDto patchUser(@PathVariable long id, @Valid @RequestBody PatchUserRequest req) {
        UserEntity user = users.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("User not found: " + id));
        if (req.fullName() != null && !req.fullName().isBlank()) {
            user.setFullName(req.fullName().trim());
        }
        if (req.password() != null && !req.password().isBlank()) {
            user.setPasswordHash(passwordEncoder.encode(req.password()));
        }
        if (req.role() != null) {
            user.setRole(req.role());
        }
        if (req.enabled() != null) {
            user.setEnabled(req.enabled());
        }
        return toUserDto(users.save(user));
    }

    // ---- Flagged Plates ----

    @GetMapping("/flagged-plates")
    @Transactional(readOnly = true)
    public List<FlaggedPlateDto> listFlaggedPlates() {
        return flaggedPlates.findAll().stream().map(AdminCrudController::toFlaggedDto).toList();
    }

    @PostMapping("/flagged-plates")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public FlaggedPlateDto createFlaggedPlate(@Valid @RequestBody CreateFlaggedPlateRequest req) {
        PlateNumber plate = PlateNumber.of(req.plate());
        if (flaggedPlates.findByPlate(plate.value()).isPresent()) {
            throw new DuplicateResourceException("Plate is already flagged: " + plate.value());
        }
        FlaggedPlateEntity saved = flaggedPlates.save(new FlaggedPlateEntity(
                plate.value(),
                req.reason().trim(),
                req.active() == null || req.active()
        ));
        return toFlaggedDto(saved);
    }

    @PatchMapping("/flagged-plates/{id}")
    @Transactional
    public FlaggedPlateDto patchFlaggedPlate(@PathVariable long id, @Valid @RequestBody PatchFlaggedPlateRequest req) {
        FlaggedPlateEntity entity = flaggedPlates.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Flagged plate not found: " + id));
        if (req.reason() != null && !req.reason().isBlank()) {
            entity.setReason(req.reason().trim());
        }
        if (req.active() != null) {
            entity.setActive(req.active());
        }
        return toFlaggedDto(flaggedPlates.save(entity));
    }

    @DeleteMapping("/flagged-plates/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void deleteFlaggedPlate(@PathVariable long id) {
        if (!flaggedPlates.existsById(id)) {
            throw new ResourceNotFoundException("Flagged plate not found: " + id);
        }
        flaggedPlates.deleteById(id);
    }

    private static LotDto toLotDto(ParkingLotEntity lot) {
        return new LotDto(
                lot.getId(), lot.getName(), lot.getAddress(),
                lot.getLatitude(), lot.getLongitude(), lot.getPlateFormat(), lot.isActive()
        );
    }

    private static SlotDto toSlotDto(SlotEntity slot) {
        return new SlotDto(
                slot.getId(),
                slot.getSection().getId(),
                slot.getSection().getCode(),
                slot.getNumber(),
                slot.label(),
                slot.getDistanceRank(),
                slot.getStatus()
        );
    }

    private static TariffDto toTariffDto(TariffEntity tariff) {
        return new TariffDto(
                tariff.getId(),
                tariff.getLot().getId(),
                tariff.getType(),
                tariff.getRatePaisa(),
                tariff.getPeakRatePaisa(),
                tariff.getPeakStart(),
                tariff.getPeakEnd(),
                tariff.getGraceMinutes()
        );
    }

    private static AdminUserDto toUserDto(UserEntity user) {
        return new AdminUserDto(
                user.getId(),
                user.getFullName(),
                user.getEmail(),
                user.getRole(),
                user.isEnabled(),
                user.getCreatedAt()
        );
    }

    private static FlaggedPlateDto toFlaggedDto(FlaggedPlateEntity entity) {
        return new FlaggedPlateDto(entity.getId(), entity.getPlate(), entity.getReason(), entity.isActive());
    }
}
