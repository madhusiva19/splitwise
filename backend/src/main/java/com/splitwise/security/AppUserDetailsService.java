package com.splitwise.security;

import com.splitwise.entity.User;
import com.splitwise.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class AppUserDetailsService implements UserDetailsService {

    private final UserRepository userRepository;

    @Override
    public UserDetails loadUserByUsername(String email) throws UsernameNotFoundException {
        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new UsernameNotFoundException("No user with email: " + email));
        return new AppUserDetails(user);
    }

    /**
     * JWT subjects are stored as user IDs (not emails), so the filter needs this
     * variant to rehydrate the authenticated principal on every request.
     */
    public UserDetails loadUserById(String userId) throws UsernameNotFoundException {
        // A few seconds of memory saves a database round trip on nearly every request; changes
        // to the user evict it (see AuthenticatedUserCache).
        User user = AuthenticatedUserCache.get(userId).orElseGet(() -> {
            User loaded = userRepository.findById(userId)
                    .orElseThrow(() -> new UsernameNotFoundException("No user with id: " + userId));
            AuthenticatedUserCache.put(loaded);
            return loaded;
        });
        return new AppUserDetails(user);
    }
}
