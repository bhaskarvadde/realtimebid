
package com.realtimebid.bid;

import java.time.LocalDateTime;
import java.util.List;

import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;

import com.realtimebid.auction.Auction;
import com.realtimebid.auction.AuctionRepository;
import com.realtimebid.bid.dto.BidEvent;
import com.realtimebid.bid.dto.BidRequest;
import com.realtimebid.exception.AuctionNotFoundException;
import com.realtimebid.exception.InvalidBidException;
import com.realtimebid.user.User;

@Service
public class BidService {

    private static final int MAX_RETRIES = 3;

    private final BidRepository bidRepository;
    private final AuctionRepository auctionRepository;
    private final BidTransactionService bidTransactionService;
    private final SimpMessagingTemplate messagingTemplate;

    public BidService(
            BidRepository bidRepository,
            AuctionRepository auctionRepository,
            BidTransactionService bidTransactionService,
            SimpMessagingTemplate messagingTemplate) {

        this.bidRepository = bidRepository;
        this.auctionRepository = auctionRepository;
        this.bidTransactionService = bidTransactionService;
        this.messagingTemplate = messagingTemplate;
    }

    public Bid placeBid(BidRequest request, User bidder) {

        int attempts = 0;

        while (true) {

            try {

                // Each attempt executes in a separate transaction.
                Bid savedBid = bidTransactionService.doPlaceBid(
                        request, bidder);

                // Send WebSocket event only after successful transaction.
                BidEvent event = new BidEvent();

                event.setAuctionId(request.getAuctionId());
                event.setAmount(savedBid.getAmount());
                event.setBidderName(bidder.getName());
                event.setTimestamp(LocalDateTime.now());

                messagingTemplate.convertAndSend(
                        "/topic/auctions/" + request.getAuctionId(),
                        event);

                return savedBid;

            } catch (OptimisticLockingFailureException e) {

                attempts++;

                if (attempts >= MAX_RETRIES) {

                    throw new InvalidBidException(
                            "Too many concurrent bids, please try again");
                }
            }
        }
    }

    public List<Bid> getBidsForAuction(Long auctionId) {

        Auction auction = auctionRepository.findById(auctionId)
                .orElseThrow(() -> new AuctionNotFoundException(
                        "Auction not found: " + auctionId));

        return bidRepository.findByAuctionOrderByCreatedAtDesc(auction);
    }

    public List<Bid> getBidsForUser(User user) {

        return bidRepository.findByBidderOrderByCreatedAtDesc(user);
    }
}
