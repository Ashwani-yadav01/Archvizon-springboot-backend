package com.archvizon.config;

import com.archvizon.constant.ProjectStatuses;
import com.archvizon.constant.Roles;
import com.archvizon.entity.*;
import com.archvizon.repository.*;
import com.archvizon.service.interfaces.StorageService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.bson.types.ObjectId;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Slf4j
@Component
@Profile("!test")
@RequiredArgsConstructor
public class DataSeeder implements CommandLineRunner {

    private final WorkspaceRepository workspaceRepository;
    private final OrganizationRepository organizationRepository;
    private final UserRepository userRepository;
    private final ProjectRepository projectRepository;
    private final ServiceRequestRepository serviceRequestRepository;
    private final AssignmentRepository assignmentRepository;
    private final AssetRepository assetRepository;
    private final DeliverableRepository deliverableRepository;
    private final RevisionRequestRepository revisionRequestRepository;
    private final ChangeOrderRepository changeOrderRepository;
    private final ActivityLogRepository activityLogRepository;
    private final StorageService storageService;
    private final PasswordEncoder passwordEncoder;

    @Override
    public void run(String... args) {
        try {
            seedDatabase();
        } catch (Exception ex) {
            log.warn("Dual-studio data seeding skipped or failed: {}", ex.getMessage());
        }
    }

    private void seedDatabase() throws IOException {
        String passwordHash = passwordEncoder.encode("Password123!");

        // STUDIO 1: XYZ Visualizations
        Workspace xyzWorkspace = workspaceRepository.findBySlug("xyz-visualizations")
            .orElseGet(() -> workspaceRepository.save(Workspace.builder()
                .name("XYZ Visualizations")
                .slug("xyz-visualizations")
                .branding(Workspace.Branding.builder()
                    .brandName("XYZ Visualizations")
                    .primaryColor("#0284c7")
                    .build())
                .plan("PRO")
                .status("ACTIVE")
                .build()));

        Organization xyzOrg = organizationRepository.findByContactEmail("owner@xyzviz.com")
            .orElseGet(() -> organizationRepository.save(Organization.builder()
                .name("ABC Developers")
                .organizationType("DEVELOPER")
                .contactEmail("owner@xyzviz.com")
                .ownerId(new ObjectId().toHexString())
                .workspaceId(xyzWorkspace.getId())
                .memberIds(new ArrayList<>())
                .build()));

        User xyzOwner = ensureUser("Ramesh Sharma (ABC Developers)", "owner@xyzviz.com", Roles.FIRM_OWNER, "FIRM",
            "ABC Developers", xyzOrg.getId(), xyzWorkspace.getId(), passwordHash);
        User xyzPM = ensureUser("Priya Verma (XYZ PM)", "pm@xyzviz.com", Roles.PROJECT_MANAGER, "FIRM",
            "XYZ Visualizations", xyzOrg.getId(), xyzWorkspace.getId(), passwordHash);
        User xyzArtist = ensureUser("Arjun Mehta (XYZ 3D Artist)", "artist@xyzviz.com", Roles.VISUALIZATION_ARTIST, "FIRM",
            "XYZ Visualizations", xyzOrg.getId(), xyzWorkspace.getId(), passwordHash);
        User xyzAdmin = ensureUser("Vikram Studio Admin", "admin@xyzviz.com", Roles.ADMIN, "FIRM",
            "XYZ Visualizations", xyzOrg.getId(), xyzWorkspace.getId(), passwordHash);

        ensureUser("Michael Developer", "owner@developer.com", Roles.FIRM_OWNER, "FIRM",
            "ABC Developers", xyzOrg.getId(), xyzWorkspace.getId(), passwordHash);
        ensureUser("Alex Administrator", "admin@archvizon.com", Roles.ADMIN, "FIRM",
            "XYZ Visualizations", xyzOrg.getId(), xyzWorkspace.getId(), passwordHash);
        ensureUser("Sarah ProjectManager", "pm@archvizon.com", Roles.PROJECT_MANAGER, "FIRM",
            "XYZ Visualizations", xyzOrg.getId(), xyzWorkspace.getId(), passwordHash);
        ensureUser("David 3DArtist", "artist@archvizon.com", Roles.VISUALIZATION_ARTIST, "FIRM",
            "XYZ Visualizations", xyzOrg.getId(), xyzWorkspace.getId(), passwordHash);

        xyzWorkspace.setOwnerId(xyzAdmin.getId());
        workspaceRepository.save(xyzWorkspace);

        xyzOrg.setOwnerId(xyzOwner.getId());
        xyzOrg.setWorkspaceId(xyzWorkspace.getId());
        xyzOrg.setMemberIds(List.of(xyzOwner.getId(), xyzPM.getId(), xyzArtist.getId(), xyzAdmin.getId()));
        organizationRepository.save(xyzOrg);

        if (projectRepository.findByNameAndWorkspaceId("Luxury Apartment, Gorakhpur", xyzWorkspace.getId()).isEmpty()) {
            Project gorakhpurProject = projectRepository.save(Project.builder()
                .projectCode("AV-XYZ-GKP01")
                .name("Luxury Apartment, Gorakhpur")
                .description("High-end 8-story residential apartment facade visualization with landscaped podium, evening lighting mood, and warm travertine cladding.")
                .propertyType("RESIDENTIAL")
                .location(Project.Location.builder()
                    .address("Civil Lines")
                    .city("Gorakhpur")
                    .country("India")
                    .build())
                .ownerId(xyzOwner.getId())
                .organizationId(xyzOrg.getId())
                .workspaceId(xyzWorkspace.getId())
                .agreement(Project.Agreement.builder()
                    .clientName("ABC Developers")
                    .budget(50000.0)
                    .currency("INR")
                    .agreedDeliverablesSummary("5 Exterior Photorealistic Renders (4K)")
                    .includedRevisionRounds(3)
                    .extraCameraAnglePrice(3000.0)
                    .majorChangePolicy("Structural facade changes, extra floors, or additional camera angles beyond the 5 agreed views require an approved Change Order.")
                    .scopeRules(List.of(
                        "Up to 3 included revision rounds on agreed camera views",
                        "Material, lighting, and landscaping tweaks included within rounds",
                        "Extra camera angles billed at ₹3,000 per view",
                        "Structural geometry changes require Change Order approval before work begins"
                    ))
                    .agreedAt(Instant.now())
                    .build())
                .status(ProjectStatuses.OWNER_REVIEW)
                .reviewToken("xyz-gorakhpur-review-2026")
                .reviewLinkEnabled(true)
                .reviewTokenCreatedAt(Instant.now())
                .deadline(Instant.now().plus(14, ChronoUnit.DAYS))
                .build());

            ServiceRequest srv = serviceRequestRepository.save(ServiceRequest.builder()
                .projectId(gorakhpurProject.getId())
                .serviceType("CGI_RENDERING")
                .requirements(ServiceRequest.Requirements.builder()
                    .viewTypes(List.of("EXTERIOR_FRONT", "EXTERIOR_DUSK", "AERIAL"))
                    .dayNight("DUSK")
                    .notes("Emphasize warm balcony cove lighting and travertine stone louvers.")
                    .build())
                .outputSpecifications(ServiceRequest.OutputSpecifications.builder()
                    .resolution("4K")
                    .aspectRatio("16:9")
                    .build())
                .status("IN_PROGRESS")
                .build());

            assignmentRepository.save(Assignment.builder()
                .projectId(gorakhpurProject.getId())
                .serviceRequestId(srv.getId())
                .assignedTo(xyzArtist.getId())
                .assignedBy(xyzPM.getId())
                .roleOnProject("VISUALIZATION_ARTIST")
                .build());

            String v1Key = "projects/xyz-gorakhpur-front-v1.svg";
            String v2Key = "projects/xyz-gorakhpur-front-v2.svg";
            long v1Size = ensureSampleSvgFile(
                v1Key,
                "Luxury Apartment, Gorakhpur — Front Elevation (v1)",
                "Initial Daytime Clay & Material Pass • XYZ Visualizations",
                "#0c4a6e",
                "#38bdf8"
            );
            long v2Size = ensureSampleSvgFile(
                v2Key,
                "Luxury Apartment, Gorakhpur — Front Elevation (v2)",
                "Updated Warm Dusk Lighting & Balcony Glass • XYZ Visualizations",
                "#1e1b4b",
                "#c2410c"
            );

            Asset assetV1 = assetRepository.save(Asset.builder()
                .projectId(gorakhpurProject.getId())
                .workspaceId(xyzWorkspace.getId())
                .serviceRequestId(srv.getId())
                .uploadedBy(xyzArtist.getId())
                .storageKey(v1Key)
                .originalName("gorakhpur-front-elevation-v1.svg")
                .mimeType("image/svg+xml")
                .size(v1Size)
                .category("PREVIEW")
                .visibility("OWNER_VISIBLE")
                .version(1)
                .build());

            Asset assetV2 = assetRepository.save(Asset.builder()
                .projectId(gorakhpurProject.getId())
                .workspaceId(xyzWorkspace.getId())
                .serviceRequestId(srv.getId())
                .uploadedBy(xyzArtist.getId())
                .storageKey(v2Key)
                .originalName("gorakhpur-front-elevation-v2.svg")
                .mimeType("image/svg+xml")
                .size(v2Size)
                .category("PREVIEW")
                .visibility("OWNER_VISIBLE")
                .version(2)
                .build());

            Deliverable delivV1 = deliverableRepository.save(Deliverable.builder()
                .projectId(gorakhpurProject.getId())
                .workspaceId(xyzWorkspace.getId())
                .serviceRequestId(srv.getId())
                .assetId(assetV1.getId())
                .deliverableType("IMAGE_RENDER")
                .version(1)
                .title("Front Facade Elevation")
                .notes("Initial daytime elevation pass for material & lighting review.")
                .uploadedBy(xyzArtist.getId())
                .reviewStatus("REVISION_REQUESTED")
                .build());

            Deliverable delivV2 = deliverableRepository.save(Deliverable.builder()
                .projectId(gorakhpurProject.getId())
                .workspaceId(xyzWorkspace.getId())
                .serviceRequestId(srv.getId())
                .assetId(assetV2.getId())
                .deliverableType("IMAGE_RENDER")
                .version(2)
                .parentDeliverableId(delivV1.getId())
                .title("Front Facade Elevation")
                .notes("Applied warm travertine tone and softened balcony glass reflection from Round 1.")
                .uploadedBy(xyzArtist.getId())
                .reviewStatus("READY_FOR_OWNER")
                .build());

            revisionRequestRepository.save(RevisionRequest.builder()
                .deliverableId(delivV1.getId())
                .projectId(gorakhpurProject.getId())
                .workspaceId(xyzWorkspace.getId())
                .requestedBy(xyzOwner.getId())
                .requestedByName(xyzOwner.getName())
                .description("Please warm up the travertine cladding tone and switch sky to golden dusk.")
                .pin(RevisionRequest.Pin.builder().x(42.5).y(36.2).locationLabel("Facade Cladding").build())
                .pinNumber(1)
                .assessment("INCLUDED")
                .assessedBy(xyzPM.getId())
                .assessedAt(Instant.now())
                .assessmentReason("Material & lighting adjustments are covered under Included Round 1.")
                .status("RESOLVED")
                .response(RevisionRequest.ResponseDetails.builder()
                    .message("Updated cladding warmth and dusk lighting in v2.")
                    .respondedBy(xyzArtist.getId())
                    .respondedAt(Instant.now())
                    .build())
                .build());

            revisionRequestRepository.save(RevisionRequest.builder()
                .deliverableId(delivV1.getId())
                .projectId(gorakhpurProject.getId())
                .workspaceId(xyzWorkspace.getId())
                .requestedBy(xyzOwner.getId())
                .requestedByName(xyzOwner.getName())
                .description("Left parapet coping texture appears stretched on corner.")
                .pin(RevisionRequest.Pin.builder().x(26.0).y(24.5).locationLabel("Left Parapet").build())
                .pinNumber(2)
                .assessment("STUDIO_CORRECTION")
                .assessedBy(xyzPM.getId())
                .assessedAt(Instant.now())
                .assessmentReason("UV mapping glitch fixed at no charge; does not count toward client rounds.")
                .status("RESOLVED")
                .response(RevisionRequest.ResponseDetails.builder()
                    .message("Fixed UV scale on parapet coping in v2.")
                    .respondedBy(xyzArtist.getId())
                    .respondedAt(Instant.now())
                    .build())
                .build());

            RevisionRequest extraAngleRev = revisionRequestRepository.save(RevisionRequest.builder()
                .deliverableId(delivV2.getId())
                .projectId(gorakhpurProject.getId())
                .workspaceId(xyzWorkspace.getId())
                .requestedBy(xyzOwner.getId())
                .requestedByName(xyzOwner.getName())
                .description("Can we also add a new rear-garden poolside night camera view?")
                .pin(RevisionRequest.Pin.builder().x(74.0).y(64.0).locationLabel("Rear Garden Angle").build())
                .pinNumber(1)
                .assessment("ADDITIONAL_WORK")
                .additionalCost(3000.0)
                .deadlineImpactDays(2)
                .assessedBy(xyzPM.getId())
                .assessedAt(Instant.now())
                .assessmentReason("New camera view beyond the 5 agreed exterior views (₹3,000 extra camera angle rate).")
                .status("OPEN")
                .build());

            ChangeOrder co = changeOrderRepository.save(ChangeOrder.builder()
                .workspaceId(xyzWorkspace.getId())
                .projectId(gorakhpurProject.getId())
                .revisionRequestIds(List.of(extraAngleRev.getId()))
                .title("Additional Rear-Garden Poolside Camera Angle")
                .reason("Requested 6th camera view outside the original 5-render package.")
                .currency("INR")
                .originalProjectPrice(50000.0)
                .additionalAmount(3000.0)
                .revisedProjectPrice(53000.0)
                .deadlineImpactDays(2)
                .status("AWAITING_APPROVAL")
                .createdBy(xyzPM.getId())
                .build());

            extraAngleRev.setChangeOrderId(co.getId());
            revisionRequestRepository.save(extraAngleRev);

            activityLogRepository.save(ActivityLog.builder()
                .actorId(xyzPM.getId())
                .actorName(xyzPM.getName())
                .projectId(gorakhpurProject.getId())
                .workspaceId(xyzWorkspace.getId())
                .action("CHANGE_ORDER_CREATED")
                .entityType("CHANGE_ORDER")
                .entityId(co.getId())
                .metadata(Map.of(
                    "title", co.getTitle(),
                    "originalProjectPrice", 50000.0,
                    "additionalAmount", 3000.0,
                    "revisedProjectPrice", 53000.0
                ))
                .build());
        }

        // STUDIO 2: Lumen 3D Studio
        Workspace lumenWorkspace = workspaceRepository.findBySlug("lumen-3d")
            .orElseGet(() -> workspaceRepository.save(Workspace.builder()
                .name("Lumen 3D Studio")
                .slug("lumen-3d")
                .branding(Workspace.Branding.builder()
                    .brandName("Lumen 3D Studio")
                    .primaryColor("#7c3aed")
                    .build())
                .plan("STARTER")
                .status("ACTIVE")
                .build()));

        Organization lumenOrg = organizationRepository.findByContactEmail("owner@lumen3d.com")
            .orElseGet(() -> organizationRepository.save(Organization.builder()
                .name("Lumen Realty Pune")
                .organizationType("DEVELOPER")
                .contactEmail("owner@lumen3d.com")
                .ownerId(new ObjectId().toHexString())
                .workspaceId(lumenWorkspace.getId())
                .memberIds(new ArrayList<>())
                .build()));

        User lumenOwner = ensureUser("Karan Joshi (Lumen Client)", "owner@lumen3d.com", Roles.FIRM_OWNER, "FIRM",
            "Lumen Realty Pune", lumenOrg.getId(), lumenWorkspace.getId(), passwordHash);
        User lumenPM = ensureUser("Neha Kulkarni (Lumen PM)", "pm@lumen3d.com", Roles.PROJECT_MANAGER, "FIRM",
            "Lumen 3D Studio", lumenOrg.getId(), lumenWorkspace.getId(), passwordHash);

        lumenWorkspace.setOwnerId(lumenPM.getId());
        workspaceRepository.save(lumenWorkspace);

        lumenOrg.setOwnerId(lumenOwner.getId());
        lumenOrg.setMemberIds(List.of(lumenOwner.getId(), lumenPM.getId()));
        organizationRepository.save(lumenOrg);

        if (projectRepository.findByNameAndWorkspaceId("Skyline Commercial Plaza, Pune", lumenWorkspace.getId()).isEmpty()) {
            projectRepository.save(Project.builder()
                .projectCode("AV-LMN-PNQ01")
                .name("Skyline Commercial Plaza, Pune")
                .description("Glass curtain-wall commercial plaza exterior & atrium render package.")
                .propertyType("COMMERCIAL")
                .location(Project.Location.builder().address("Baner Road").city("Pune").country("India").build())
                .ownerId(lumenOwner.getId())
                .organizationId(lumenOrg.getId())
                .workspaceId(lumenWorkspace.getId())
                .agreement(Project.Agreement.builder()
                    .clientName("Lumen Realty Pune")
                    .budget(75000.0)
                    .currency("INR")
                    .agreedDeliverablesSummary("4 Commercial Exterior + 2 Atrium Renders")
                    .includedRevisionRounds(2)
                    .extraCameraAnglePrice(4500.0)
                    .majorChangePolicy("Structural changes require Change Order approval.")
                    .scopeRules(List.of("2 included revision rounds"))
                    .agreedAt(Instant.now())
                    .build())
                .status(ProjectStatuses.IN_PROGRESS)
                .reviewToken("lumen-pune-review-2026")
                .reviewLinkEnabled(true)
                .reviewTokenCreatedAt(Instant.now())
                .build());
        }

        log.info("Dual-studio database seeding complete.");
    }

    private User ensureUser(
        String name,
        String email,
        String role,
        String accountType,
        String orgName,
        String orgId,
        String workspaceId,
        String passwordHash
    ) {
        return userRepository.findByEmail(email)
            .map(existing -> {
                existing.setWorkspaceId(workspaceId);
                if (existing.getOrganizationId() == null) existing.setOrganizationId(orgId);
                return userRepository.save(existing);
            })
            .orElseGet(() -> userRepository.save(User.builder()
                .name(name)
                .email(email)
                .role(role)
                .accountType(accountType)
                .organization(orgName)
                .organizationId(orgId)
                .workspaceId(workspaceId)
                .passwordHash(passwordHash)
                .accountStatus("ACTIVE")
                .build()));
    }

    private long ensureSampleSvgFile(String relativeKey, String title, String subtitle, String bgTop, String bgBottom) throws IOException {
        String svg = """
            <?xml version="1.0" encoding="UTF-8"?>
            <svg xmlns="http://www.w3.org/2000/svg" width="1280" height="720" viewBox="0 0 1280 720">
              <defs>
                <linearGradient id="sky" x1="0" y1="0" x2="0" y2="1">
                  <stop offset="0%%" stop-color="%s" />
                  <stop offset="100%%" stop-color="%s" />
                </linearGradient>
              </defs>
              <rect width="1280" height="720" fill="url(#sky)" />
              <rect x="0" y="540" width="1280" height="180" fill="#1e293b" />
              <rect x="260" y="160" width="760" height="380" rx="8" fill="#0f172a" stroke="#38bdf8" stroke-width="3" />
              <rect x="310" y="210" width="180" height="120" fill="#0284c7" opacity="0.35" stroke="#7dd3fc" stroke-width="2" />
              <rect x="540" y="210" width="200" height="120" fill="#0284c7" opacity="0.35" stroke="#7dd3fc" stroke-width="2" />
              <rect x="790" y="210" width="180" height="120" fill="#f59e0b" opacity="0.35" stroke="#fcd34d" stroke-width="2" />
              <rect x="310" y="370" width="660" height="130" fill="#1e293b" stroke="#64748b" stroke-width="2" />
              <text x="640" y="95" text-anchor="middle" fill="#f8fafc" font-family="Arial, sans-serif" font-size="30" font-weight="bold">%s</text>
              <text x="640" y="640" text-anchor="middle" fill="#94a3b8" font-family="monospace" font-size="20">%s</text>
            </svg>
            """.formatted(bgTop, bgBottom, title, subtitle);
        byte[] bytes = svg.getBytes(StandardCharsets.UTF_8);
        storageService.saveBuffer(relativeKey, bytes, "image/svg+xml");
        return bytes.length;
    }
}
