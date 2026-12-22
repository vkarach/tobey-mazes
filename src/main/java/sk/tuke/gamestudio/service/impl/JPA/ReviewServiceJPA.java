package sk.tuke.gamestudio.service.impl.JPA;

import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import sk.tuke.gamestudio.entity.Review;
import sk.tuke.gamestudio.repository.ReviewRepository;
import sk.tuke.gamestudio.service.ReviewService;
import sk.tuke.gamestudio.service.exception.ReviewException;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

@Profile("server")
@Service
public class ReviewServiceJPA implements ReviewService {
    private static final int MAX_COMMENT_LENGTH = 100;

    private final ReviewRepository reviewRepository;

    public ReviewServiceJPA(ReviewRepository reviewRepository) {
        this.reviewRepository = reviewRepository;
    }

    @Override
    public void addOrUpdateReview(Review review) {
        if (review.getRating() < 1 || review.getRating() > 5) {
            throw new ReviewException("Rating must be 1 to 5");
        }
        if (review.getComment() != null && review.getComment().length() > MAX_COMMENT_LENGTH) {
            throw new ReviewException("Comment is too long");
        }
        review.setUpdatedAt(LocalDateTime.now());
        reviewRepository.save(review);
    }

    @Override
    public Review getReview(int userId) {
        Optional<Review> review =  reviewRepository.findByUserId(userId);
        return review.orElse(null);
    }

    @Override
    public List<Review> getAllReviews() {
        List<Review> reviews = reviewRepository.findAll();
        reviews.sort(Comparator
                .comparingInt(Review::getRating).reversed()
                .thenComparing(r -> r.getUpdatedAt() == null ? LocalDateTime.MIN : r.getUpdatedAt(), Comparator.reverseOrder())
                .thenComparing(r -> r.getComment() != null && !r.getComment().isEmpty() ? 0 : 1));
        return reviews;
    }

    @Override
    public Float getOverallRating() {
        Double avg = reviewRepository.getOverallRating();
        return avg != null ? avg.floatValue() : 0f;
    }

}
