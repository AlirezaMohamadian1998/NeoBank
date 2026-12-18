package com.neobank.neobank.creditaccount;

import com.neobank.neobank.card.credit.CreditCard;
import com.neobank.neobank.card.credit.CreditCardRepository;
import com.neobank.neobank.creditaccount.dto.CreditAccountResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class CreditAccountService {

    private final CreditAccountRepository creditAccountRepository;

    private final CreditCardRepository creditCardRepository;

    @Transactional(readOnly = true)
    public Page<CreditAccountResponse> getCreditAccounts(String email, Pageable pageable) {
        // The query orders newest first itself, so a client's sort is dropped
        Page<CreditAccount> creditAccounts = creditAccountRepository.findAllByCustomer_EmailOrderByCreatedAtDescIdDesc(
                email,
                PageRequest.of(pageable.getPageNumber(), pageable.getPageSize())
        );

        Map<Long, List<CreditCard>> cardsByAccountId = creditAccounts.isEmpty()
                ? Map.of()
                : creditCardRepository.findAllByCreditAccountInOrderByCreatedAtDescIdDesc(creditAccounts.getContent())
                        .stream()
                        .collect(Collectors.groupingBy(card -> card.getCreditAccount().getId()));

        return creditAccounts.map(creditAccount -> CreditAccountMapper.toResponse(
                creditAccount,
                cardsByAccountId.getOrDefault(creditAccount.getId(), List.of())
        ));
    }

    @Transactional(readOnly = true)
    public CreditAccountResponse getCreditAccount(String accountNumber, String email) {
        CreditAccount creditAccount = findOwnedCreditAccount(accountNumber, email);
        List<CreditCard> cards = creditCardRepository.findAllByCreditAccountOrderByCreatedAtDescIdDesc(creditAccount);

        return CreditAccountMapper.toResponse(creditAccount, cards);
    }

    private CreditAccount findOwnedCreditAccount(String accountNumber, String email) {
        return creditAccountRepository.findByAccountNumberAndCustomer_Email(accountNumber, email)
                .orElseThrow(() -> new CreditAccountNotFoundException("Credit account not found"));
    }
}
