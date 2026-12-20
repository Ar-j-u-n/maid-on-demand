package com.maidondemand.testing

// The built-in backend ships in the customer app (module :builtin). Tests have always called its parts by these
// names in this package; they stay, so a test reads "FakeServer" where it stands in for the maid-booking server.

typealias FakeServer = com.maidondemand.builtin.BuiltInServer
typealias FakeMaidApi = com.maidondemand.builtin.BuiltInMaidApi

typealias BookingEvent = com.maidondemand.builtin.BookingEvent
typealias BookingTransitions = com.maidondemand.builtin.BookingTransitions
typealias BusinessRules = com.maidondemand.builtin.BusinessRules
typealias CancellationPolicy = com.maidondemand.builtin.CancellationPolicy
typealias DateProblem = com.maidondemand.builtin.DateProblem
typealias ProfessionalSearch = com.maidondemand.builtin.ProfessionalSearch
typealias RefundTier = com.maidondemand.builtin.RefundTier
typealias SeedData = com.maidondemand.builtin.SeedData
typealias SlotProblem = com.maidondemand.builtin.SlotProblem
typealias SlotRules = com.maidondemand.builtin.SlotRules
typealias Surcharge = com.maidondemand.builtin.Surcharge
typealias WalletBook = com.maidondemand.builtin.WalletBook
