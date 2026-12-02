
package com.realtimebid.bid;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.realtimebid.auction.Auction;
import com.realtimebid.auction.AuctionRepository;
import com.realtimebid.auction.AuctionStatus;
import com.realtimebid.bid.dto.BidRequest;
import com.realtimebid.exception.AuctionNotFoundException;
import com.realtimebid.exception.InvalidBidException;
import com.realtimebid.user.User;

@Service
public class BidTransactionService {

    private final BidRepository bidRepository;
    private final AuctionRepository auctionRepository;

    public BidTransactionService(
            BidRepository bidRepository,
            AuctionRepository auctionRepository) {

        this.bidRepository = bidRepository;
        this.auctionRepository = auctionRepository;
    }

    @Transactional
    public Bid doPlaceBid(BidRequest request, User bidder) {

        // 1. Fetch the latest auction data
        Auction auction = auctionRepository.findById(request.getAuctionId())
                .orElseThrow(() -> new AuctionNotFoundException(
                        "Auction not found: " + request.getAuctionId()));

        // 2. Validate auction status
        if (auction.getStatus() != AuctionStatus.ACTIVE) {
            throw new InvalidBidException(
                    "Bidding is only open on live auctions");
        }

        // 3. Prevent sellers from bidding on their own auctions
        if (auction.getSeller().getId().equals(bidder.getId())) {
            throw new InvalidBidException(
                    "Cannot bid on your own auction");
        }

        // 4. Determine the current minimum acceptable bid
        BigDecimal floor = auction.getCurrentHighestBid() != null
                ? auction.getCurrentHighestBid()
                : auction.getStartingPrice();

        // 5. Validate the submitted bid
        if (request.getAmount().compareTo(floor) <= 0) {
            throw new InvalidBidException(
                    "Bid must be higher than " + floor);
        }

        // 6. Create and save the bid
        Bid bid = new Bid();
        bid.setAuction(auction);
        bid.setBidder(bidder);
        bid.setAmount(request.getAmount());

        Bid savedBid = bidRepository.save(bid);

        // 7. Update auction's highest bid
        auction.setCurrentHighestBid(request.getAmount());

        // 8. Anti-sniping protection
        // Extend auction when a bid arrives within the final 2 minutes.
        LocalDateTime now = LocalDateTime.now();

        LocalDateTime antiSnipeThreshold =
                auction.getEndTime().minusMinutes(2);

        if (now.isAfter(antiSnipeThreshold)) {
            auction.setEndTime(now.plusMinutes(2));
        }

        // 9. Flush auction update to detect optimistic locking conflicts
        auctionRepository.saveAndFlush(auction);

        // Both bid and auction updates commit together.
        return savedBid;
    }
}
