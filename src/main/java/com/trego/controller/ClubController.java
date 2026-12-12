package com.trego.controller;

import com.trego.dto.ApiResponse;
import com.trego.dto.billing.ClubDto;
import com.trego.dto.billing.CreateClubRequest;
import com.trego.dto.billing.JoinClubRequest;
import com.trego.security.FirebaseUserPrincipal;
import com.trego.service.ClubService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/clubs")
public class ClubController {

    private final ClubService clubService;

    public ClubController(ClubService clubService) {
        this.clubService = clubService;
    }

    @PostMapping
    public ResponseEntity<ApiResponse<ClubDto>> create(@RequestBody(required = false) CreateClubRequest request,
                                                       @AuthenticationPrincipal FirebaseUserPrincipal principal) {
        if (principal == null || principal.getUser() == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        ClubDto club = clubService.create(principal.getUser(), request == null ? null : request.getName());
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success("Club created", club));
    }

    @GetMapping("/mine")
    public ResponseEntity<ApiResponse<List<ClubDto>>> mine(@AuthenticationPrincipal FirebaseUserPrincipal principal) {
        if (principal == null || principal.getUser() == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        return ResponseEntity.ok(ApiResponse.success("Clubs retrieved", clubService.listMine(principal.getUser())));
    }

    @GetMapping("/{clubId}")
    public ResponseEntity<ApiResponse<ClubDto>> get(@PathVariable String clubId,
                                                    @AuthenticationPrincipal FirebaseUserPrincipal principal) {
        if (principal == null || principal.getUser() == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        return ResponseEntity.ok(ApiResponse.success("Club retrieved", clubService.get(principal.getUser(), clubId)));
    }

    @PostMapping("/join")
    public ResponseEntity<ApiResponse<ClubDto>> join(@RequestBody(required = false) JoinClubRequest request,
                                                     @AuthenticationPrincipal FirebaseUserPrincipal principal) {
        if (principal == null || principal.getUser() == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        return ResponseEntity.ok(ApiResponse.success("Joined club",
                clubService.join(principal.getUser(), request == null ? null : request.getCode())));
    }

    @PostMapping("/{clubId}/join-code")
    public ResponseEntity<ApiResponse<ClubDto>> rotateJoinCode(@PathVariable String clubId,
                                                               @AuthenticationPrincipal FirebaseUserPrincipal principal) {
        if (principal == null || principal.getUser() == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        return ResponseEntity.ok(ApiResponse.success("Join code changed",
                clubService.rotateJoinCode(principal.getUser(), clubId)));
    }

    @DeleteMapping("/{clubId}/members/{memberId}")
    public ResponseEntity<ApiResponse<Void>> removeMember(@PathVariable String clubId, @PathVariable String memberId,
                                                          @AuthenticationPrincipal FirebaseUserPrincipal principal) {
        if (principal == null || principal.getUser() == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        clubService.removeMember(principal.getUser(), clubId, memberId);
        return ResponseEntity.ok(ApiResponse.success("Member removed"));
    }
}
